package dev.nestaida.mtr4atc.fabric.tsc;

import dev.nestaida.mtr4atc.common.VehicleCommandMailbox;
import dev.nestaida.mtr4atc.common.VehicleSignalStateStore;
import dev.nestaida.mtr4atc.fabric.VehicleScriptRuntime;
import org.mtr.core.data.Vehicle;
import org.mtr.core.simulation.Simulator;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

import java.util.List;
import java.util.Comparator;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Server-authoritative adapter keyed by dimension and runtime consist ID. */
public final class VehicleCommandDispatcher {
    private static final long TARGET_TTL_NANOS = 10_000_000_000L;
    private static final int MAX_TARGETS = 4096;
    private static final VehicleCommandMailbox MAILBOX = new VehicleCommandMailbox(8192);
    private static final VehicleSignalStateStore SIGNAL_STATES = new VehicleSignalStateStore(8192);
    private static final ConcurrentHashMap<Key, Target> TARGETS = new ConcurrentHashMap<>();
    private static final AtomicLong SEQUENCE = new AtomicLong();

    private VehicleCommandDispatcher() {}

    public static void register(Vehicle vehicle, Simulator simulator, dev.nestaida.mtr4atc.common.VehicleSnapshot snapshot) {
        if (vehicle == null || simulator == null) return;
        Key key = new Key(simulator.dimension, vehicle.getId());
        if (!TARGETS.containsKey(key) && TARGETS.size() >= MAX_TARGETS) return;
        TARGETS.compute(key, (ignored, current) -> {
            if (current != null && current.vehicle == vehicle && current.simulator == simulator) {
                current.leadingVehicleId = leadingVehicleId(vehicle);
                current.lastSeenNanos = System.nanoTime();
                current.snapshot = snapshot;
                return current;
            }
            if (current != null) VehicleScriptRuntime.clearVehicle(current.vehicle);
            return new Target(vehicle, simulator, leadingVehicleId(vehicle), System.nanoTime(), snapshot);
        });
    }

    private static String leadingVehicleId(Vehicle vehicle) {
        var cars = vehicle.vehicleExtraData.immutableVehicleCars;
        if (cars.isEmpty()) return null;
        int leadingIndex = vehicle.getReversed() ? cars.size() - 1 : 0;
        return cars.get(leadingIndex).getVehicleId();
    }

    public static void unregister(String dimension, long consistId) {
        Key key = new Key(dimension, consistId);
        Target removed = TARGETS.remove(key);
        if (removed != null) VehicleScriptRuntime.clearVehicle(removed.vehicle);
        MAILBOX.remove(dimension, consistId);
        SIGNAL_STATES.remove(dimension, consistId);
    }

    public static boolean submit(String dimension, long consistId, int value) {
        if (dimension == null || dimension.isBlank()) return false;
        Key key = new Key(dimension, consistId);
        Target target = TARGETS.get(key);
        if (target == null || System.nanoTime() - target.lastSeenNanos > TARGET_TTL_NANOS) return false;
        long sequence = SEQUENCE.incrementAndGet();
        // Publish synchronously on the server thread so client API queries cannot observe
        // the previous signal while the simulator-thread mailbox task is still queued.
        if (!SIGNAL_STATES.publish(dimension, consistId, sequence, value, System.nanoTime())) return false;
        target.simulator.run(() -> {
            if (TARGETS.get(key) != target || !target.vehicle.isValid()
                    || target.vehicle.getId() != consistId || !target.simulator.dimension.equals(dimension)) {
                SIGNAL_STATES.removeIfSequence(dimension, consistId, sequence);
                return;
            }
            if (MAILBOX.publish(dimension, consistId, sequence, value)
                    && target.leadingVehicleId != null
                    && VehicleScriptRuntime.execute(target.vehicle, target.leadingVehicleId, value)) {
                MAILBOX.consume(dimension, consistId);
            }
        });
        return true;
    }

    /**
     * Queue a manual stop recovery for the MTR vehicle whose active driver is the requesting player.
     * The driver identity is revalidated on the owning simulator thread before changing state.
     */
    public static boolean requestManualStopRecovery(ServerPlayerEntity player) {
        if (player == null || player.getServer() == null) return false;
        var worldId = player.getServerWorld().getRegistryKey().getValue();
        String dimension = worldId.getNamespace() + "/" + worldId.getPath();
        for (var entry : TARGETS.entrySet()) {
            Key key = entry.getKey();
            Target target = entry.getValue();
            if (!target.simulator.dimension.equals(dimension)
                    || !target.simulator.isRiding(player.getUuid(), target.vehicle.getId())) continue;
            target.simulator.run(() -> {
                if (TARGETS.get(key) != target) return;
                boolean[] isDriver = {false};
                target.vehicle.vehicleExtraData.iterateRidingEntities(ridingEntity -> {
                    if (ridingEntity.uuid.equals(player.getUuid()) && ridingEntity.isDriver()) isDriver[0] = true;
                });
                final String message;
                if (!isDriver[0]) {
                    message = "ATC recovery denied: you are not the active driver of this vehicle.";
                } else if (VehicleScriptRuntime.recoverManualStop(target.vehicle)) {
                    message = "ATC stop acknowledged. Apply a fresh manual power input to depart.";
                } else {
                    message = "No manual ATC stop is awaiting recovery.";
                }
                player.getServer().execute(() -> player.sendMessage(Text.literal(message), false));
            });
            return true;
        }
        return false;
    }

    public static VehicleSignalStateStore.Lookup latestSignalState(String dimension, long consistId) {
        Target target = TARGETS.get(new Key(dimension, consistId));
        if (target == null || System.nanoTime() - target.lastSeenNanos > TARGET_TTL_NANOS)
            return VehicleSignalStateStore.Lookup.unknown();
        return SIGNAL_STATES.lookup(dimension, consistId, System.nanoTime());
    }

    /** Diagnostic snapshot for a missing or expired runtime target. */
    public static String signalStateDiagnostics(String dimension, long consistId) {
        long now = System.nanoTime();
        Target target = TARGETS.get(new Key(dimension, consistId));
        if (target == null) {
            boolean sameIdOtherDimension = TARGETS.keySet().stream()
                    .anyMatch(key -> key.consistId() == consistId && !key.dimension().equals(dimension));
            String tracked = TARGETS.entrySet().stream()
                    .limit(8)
                    .map(entry -> {
                        Target candidate = entry.getValue();
                        long ageMs = Math.max(0, now - candidate.lastSeenNanos) / 1_000_000L;
                        return entry.getKey().dimension() + ":" + entry.getKey().consistId()
                                + "(ageMs=" + ageMs
                                + ",valid=" + candidate.vehicle.isValid() + ")";
                    })
                    .collect(java.util.stream.Collectors.joining(",", "[", "]"));
            return "target=ABSENT sameIdOtherDimension=" + sameIdOtherDimension
                    + " trackedTargets=" + TARGETS.size() + " tracked=" + tracked
                    + " " + VehicleSnapshotBridge.activeScanDiagnostics();
        }
        long ageMillis = Math.max(0, now - target.lastSeenNanos) / 1_000_000L;
        return "target=PRESENT targetAgeMs=" + ageMillis
                + " targetExpired=" + (now - target.lastSeenNanos > TARGET_TTL_NANOS)
                + " vehicleValid=" + target.vehicle.isValid()
                + " vehicleIdMatches=" + (target.vehicle.getId() == consistId)
                + " simulatorDimension=" + target.simulator.dimension
                + " trackedTargets=" + TARGETS.size();
    }
    public static Integer consume(String dimension, long consistId) {
        return MAILBOX.consume(dimension, consistId);
    }

    public static void expireTargets(long nowNanos) {
        TARGETS.entrySet().removeIf(entry -> {
            if (nowNanos - entry.getValue().lastSeenNanos <= TARGET_TTL_NANOS) return false;
            VehicleScriptRuntime.clearVehicle(entry.getValue().vehicle);
            MAILBOX.remove(entry.getKey().dimension(), entry.getKey().consistId());
            SIGNAL_STATES.remove(entry.getKey().dimension(), entry.getKey().consistId());
            return true;
        });
    }

    public static List<NearbyVehicle> nearbyVehicles(String dimension, double x, double y, double z, double radius) {
        double radiusSquared = radius * radius;
        long now = System.nanoTime();
        return TARGETS.values().stream()
                .filter(target -> target.simulator.dimension.equals(dimension))
                .filter(target -> now - target.lastSeenNanos <= TARGET_TTL_NANOS)
                .map(target -> {
                    var snapshot = target.snapshot;
                    double dx = snapshot.headX() - x;
                    double dy = snapshot.headY() - y;
                    double dz = snapshot.headZ() - z;
                    return new NearbyVehicle(snapshot, dx * dx + dy * dy + dz * dz);
                })
                .filter(vehicle -> vehicle.distanceSquared() <= radiusSquared)
                .sorted(Comparator.comparingDouble(NearbyVehicle::distanceSquared)
                        .thenComparingLong(vehicle -> vehicle.snapshot().consistId()))
                .toList();
    }

    public record NearbyVehicle(dev.nestaida.mtr4atc.common.VehicleSnapshot snapshot, double distanceSquared) {}

    public static Double speedLimitKmh(String dimension, long consistId) {
        Target target = TARGETS.get(new Key(dimension, consistId));
        if (target == null) return null;
        double limit = VehicleScriptRuntime.speedLimitKmh(target.vehicle);
        return Double.isFinite(limit) ? limit : null;
    }

    public static int trackedTargets() { return TARGETS.size(); }
    public static int pendingCommands() { return MAILBOX.pendingCount(); }

    public static void clear() {
        TARGETS.values().forEach(target -> VehicleScriptRuntime.clearVehicle(target.vehicle));
        TARGETS.clear();
        MAILBOX.clear();
        SIGNAL_STATES.clear();
        VehicleScriptRuntime.clearAll();
    }

    private record Key(String dimension, long consistId) {}

    private static final class Target {
        private final Vehicle vehicle;
        private final Simulator simulator;
        private volatile String leadingVehicleId;
        private volatile long lastSeenNanos;
        private volatile dev.nestaida.mtr4atc.common.VehicleSnapshot snapshot;

        private Target(Vehicle vehicle, Simulator simulator, String leadingVehicleId, long lastSeenNanos, dev.nestaida.mtr4atc.common.VehicleSnapshot snapshot) {
            this.vehicle = vehicle;
            this.simulator = simulator;
            this.leadingVehicleId = leadingVehicleId;
            this.lastSeenNanos = lastSeenNanos;
            this.snapshot = snapshot;
        }
    }
}
