package dev.nestaida.mtr4atc.fabric.tsc;

import dev.nestaida.mtr4atc.common.VehicleCommandMailbox;
import dev.nestaida.mtr4atc.common.VehicleSignalStateStore;
import dev.nestaida.mtr4atc.fabric.VehicleScriptRuntime;
import org.mtr.core.data.Vehicle;
import org.mtr.core.simulation.Simulator;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Server-authoritative adapter keyed by dimension and runtime consist ID. */
public final class VehicleCommandDispatcher {
    private static final long TARGET_TTL_NANOS = 10_000_000_000L;
    private static final int MAX_TARGETS = 4096;
    private static final VehicleCommandMailbox MAILBOX = new VehicleCommandMailbox(8192);
    private static final VehicleSignalStateStore SIGNAL_STATES = new VehicleSignalStateStore(8192, TARGET_TTL_NANOS);
    private static final ConcurrentHashMap<Key, Target> TARGETS = new ConcurrentHashMap<>();
    private static final AtomicLong SEQUENCE = new AtomicLong();

    private VehicleCommandDispatcher() {}

    /** Called from server-side Vehicle.simulate while the owning Simulator context is active. */
    public static void register(Vehicle vehicle, Simulator simulator) {
        if (vehicle == null || simulator == null) return;
        Key key = new Key(simulator.dimension, vehicle.getId());
        if (!TARGETS.containsKey(key) && TARGETS.size() >= MAX_TARGETS) return;
        TARGETS.compute(key, (ignored, current) -> {
            if (current != null && current.vehicle == vehicle && current.simulator == simulator) {
                current.leadingVehicleId = leadingVehicleId(vehicle);
                current.lastSeenNanos = System.nanoTime();
                return current;
            }
            return new Target(vehicle, simulator, leadingVehicleId(vehicle), System.nanoTime());
        });
    }

    private static String leadingVehicleId(Vehicle vehicle) {
        var cars = vehicle.vehicleExtraData.immutableVehicleCars;
        if (cars.isEmpty()) return null;
        int leadingIndex = vehicle.getReversed() ? cars.size() - 1 : 0;
        return cars.get(leadingIndex).getVehicleId();
    }

    /** Remove both the live handle and any not-yet-consumed command on route exit. */
    public static void unregister(String dimension, long consistId) {
        Key key = new Key(dimension, consistId);
        TARGETS.remove(key);
        MAILBOX.remove(dimension, consistId);
        SIGNAL_STATES.remove(dimension, consistId);
    }

    /**
     * Schedules an opaque integer for the exact current target.
     * true means scheduled on TSC; mailbox publication is asynchronous.
     */
    public static boolean submit(String dimension, long consistId, int value) {
        if (dimension == null || dimension.isBlank()) return false;
        Key key = new Key(dimension, consistId);
        Target target = TARGETS.get(key);
        if (target == null || System.nanoTime() - target.lastSeenNanos > TARGET_TTL_NANOS) return false;
        long sequence = SEQUENCE.incrementAndGet();
        target.simulator.run(() -> {
            if (TARGETS.get(key) != target || !target.vehicle.isValid()) return;
            if (target.vehicle.getId() != consistId || !target.simulator.dimension.equals(dimension)) return;
            // The public latest-state API is independent from the one-shot mailbox.
            // A full command mailbox must not suppress publication of the accepted signal value.
            SIGNAL_STATES.publish(dimension, consistId, sequence, value, System.nanoTime());
            if (MAILBOX.publish(dimension, consistId, sequence, value)
                    && target.leadingVehicleId != null
                    && VehicleScriptRuntime.execute(target.vehicle, target.leadingVehicleId, value)) {
                MAILBOX.consume(dimension, consistId);
            }
        });
        return true;
    }

    /** Latest server-accepted signal state; independent from one-shot command consumption. */
    public static VehicleSignalStateStore.Lookup latestSignalState(String dimension, long consistId) {
        Target target = TARGETS.get(new Key(dimension, consistId));
        if (target == null || System.nanoTime() - target.lastSeenNanos > TARGET_TTL_NANOS)
            return VehicleSignalStateStore.Lookup.unknown();
        return SIGNAL_STATES.lookup(dimension, consistId, System.nanoTime());
    }

    /** One-shot mailbox read; an execution engine must explicitly consume this value. */
    public static Integer consume(String dimension, long consistId) {
        return MAILBOX.consume(dimension, consistId);
    }

    public static void expireTargets(long nowNanos) {
        TARGETS.entrySet().removeIf(entry -> {
            if (nowNanos - entry.getValue().lastSeenNanos <= TARGET_TTL_NANOS) return false;
            MAILBOX.remove(entry.getKey().dimension(), entry.getKey().consistId());
            SIGNAL_STATES.remove(entry.getKey().dimension(), entry.getKey().consistId());
            return true;
        });
    }

    public static int trackedTargets() { return TARGETS.size(); }
    public static int pendingCommands() { return MAILBOX.pendingCount(); }

    public static void clear() {
        TARGETS.clear();
        MAILBOX.clear();
        SIGNAL_STATES.clear();
    }

    private record Key(String dimension, long consistId) {}

    private static final class Target {
        private final Vehicle vehicle;
        private final Simulator simulator;
        private volatile String leadingVehicleId;
        private volatile long lastSeenNanos;

        private Target(Vehicle vehicle, Simulator simulator, String leadingVehicleId, long lastSeenNanos) {
            this.vehicle = vehicle;
            this.simulator = simulator;
            this.leadingVehicleId = leadingVehicleId;
            this.lastSeenNanos = lastSeenNanos;
        }
    }
}
