package dev.nestaida.mtr4atc.fabric.tsc;

import dev.nestaida.mtr4atc.common.TransponderCrossing;
import dev.nestaida.mtr4atc.common.TransponderCrossingTracker;
import dev.nestaida.mtr4atc.common.TransponderVolume;
import dev.nestaida.mtr4atc.common.Vec3;
import dev.nestaida.mtr4atc.common.VehicleSnapshot;
import dev.nestaida.mtr4atc.common.VehicleSnapshotEventGate;
import dev.nestaida.mtr4atc.common.VehicleSnapshotHandoff;
import dev.nestaida.mtr4atc.fabric.Mtr4AtcFabric;
import dev.nestaida.mtr4atc.fabric.mixin.access.VehicleSchemaAccessor;
import org.mtr.core.data.Position;
import org.mtr.core.data.VehiclePosition;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.Object2ObjectAVLTreeMap;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.ObjectArrayList;
import dev.nestaida.mtr4atc.fabric.TransponderRegistry;
import org.mtr.core.data.Vehicle;
import org.mtr.core.simulation.Simulator;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.lang.reflect.Field;
import java.util.concurrent.atomic.LongAdder;

/**
 * Minimal TSC bridge for manually placed transponder terminals.
 * MTR remains the sole owner of route, signal-block and vehicle-reservation state.
 */
public final class VehicleSnapshotBridge {
    private static final int QUEUE_CAPACITY = 4096;
    private static final long STALE_AFTER_NANOS = 10_000_000_000L;
    private static final VehicleSnapshotHandoff HANDOFF =
            new VehicleSnapshotHandoff(QUEUE_CAPACITY, STALE_AFTER_NANOS);
    private static final ArrayBlockingQueue<VehicleSnapshot> SERVER_EVENTS =
            new ArrayBlockingQueue<>(QUEUE_CAPACITY);
    private static final TransponderCrossingTracker CROSSINGS = new TransponderCrossingTracker();
    private static final VehicleSnapshotEventGate SERVER_EVENT_GATE =
            new VehicleSnapshotEventGate(STALE_AFTER_NANOS);
    private static final LongAdder droppedServerEvents = new LongAdder();
    private static final LongAdder detectedCrossings = new LongAdder();
    private static volatile Field sidingVehiclesField;
    // The per-vehicle simulate mixin is the normal hot path. Keep the full reflective
    // siding scan only as a low-frequency recovery/index refresh, not once per tick.
    private static final long ACTIVE_SCAN_INTERVAL_NANOS = 2_000_000_000L;
    private static final Map<Simulator, Long> ACTIVE_SCAN_SCHEDULE =
            Collections.synchronizedMap(new WeakHashMap<>());

    private VehicleSnapshotBridge() {}

    /** Called at the tail of server-side Vehicle.simulate while its Simulator context is active. */
    public static void capture(Vehicle vehicle, boolean clientSide,
            ObjectArrayList<Object2ObjectAVLTreeMap<Position, Object2ObjectAVLTreeMap<Position, VehiclePosition>>> vehiclePositions) {
        if (clientSide) return;
        Simulator simulator = SimulatorContext.current();
        if (simulator == null) return;

        boolean onRoute = vehicle.getIsOnRoute();
        var head = onRoute ? vehicle.getHeadPosition() : null;
        if (onRoute && head == null) return;
        if (!onRoute) {
            VehicleCommandDispatcher.unregister(simulator.dimension, vehicle.getId());
            CROSSINGS.forgetVehicle(simulator.dimension, vehicle.getId());
        }

        List<String> cars = new ArrayList<>();
        vehicle.vehicleExtraData.immutableVehicleCars.forEach(car -> cars.add(car.getVehicleId()));
        List<Vec3> footprint = new ArrayList<>();
        vehicle.getVehicleCarsAndPositions().forEach(carAndPositions ->
                carAndPositions.right().forEach(pair -> {
                    var first = pair.left();
                    var second = pair.right();
                    footprint.add(new Vec3(first.x(), first.y(), first.z()));
                    footprint.add(new Vec3(second.x(), second.y(), second.z()));
                }));

        double railProgress = ((VehicleSchemaAccessor) vehicle).mtr4atc$getRailProgress();
        double horizon = TransponderRegistry.maximumDynamicDistanceMeters(simulator.dimension);
        double nearestObstacleDistance = horizon > 0
                ? TscOccupancyDistance.nearestOccupiedDistanceMeters(vehicle, vehiclePositions, railProgress, horizon)
                : Double.NaN;
        int blockHorizon = TransponderRegistry.maximumDynamicBlockCount(simulator.dimension);
        int nearestOccupiedBlockCount = blockHorizon > 0
                ? TscSignalBlockOccupancy.nearestOccupiedBlockCount(vehicle, vehiclePositions, railProgress, blockHorizon)
                : -1;
        VehicleSnapshot snapshot = new VehicleSnapshot(
                simulator.dimension, vehicle.getId(), onRoute, vehicle.getReversed(), vehicle.isMoving(),
                head == null ? 0 : head.x(), head == null ? 0 : head.y(), head == null ? 0 : head.z(),
                cars, System.nanoTime(), footprint, nearestObstacleDistance, nearestOccupiedBlockCount);
        if (onRoute) VehicleCommandDispatcher.register(vehicle, simulator, snapshot);
        HANDOFF.offer(snapshot);
        if (!SERVER_EVENTS.offer(snapshot)) {
            droppedServerEvents.increment();
            Mtr4AtcFabric.LOGGER.error(
                    "Transponder telemetry queue is full in {}; this crossing event was dropped",
                    simulator.dimension);
        }
    }

    /**
     * Refresh the diagnostic vehicle index from TSC's authoritative active-vehicle
     * collections. This deliberately does not depend on Vehicle.simulate mixin callbacks.
     * Must run on the owning Simulator thread.
     */
    private static volatile long lastActiveScanNanos;
    private static volatile String lastActiveScanDimension = "none";
    private static volatile int lastActiveScanSidings;
    private static volatile int lastActiveScanVehicles;
    private static volatile int lastActiveScanOnRoute;
    private static volatile int lastActiveScanRegistered;
    private static volatile int lastActiveScanMissingHead;

    public static void captureActiveVehicles(Simulator simulator) {
        if (simulator == null) return;
        long scanStartedAt = System.nanoTime();
        synchronized (ACTIVE_SCAN_SCHEDULE) {
            Long previousScan = ACTIVE_SCAN_SCHEDULE.get(simulator);
            if (previousScan != null && scanStartedAt - previousScan < ACTIVE_SCAN_INTERVAL_NANOS) return;
            ACTIVE_SCAN_SCHEDULE.put(simulator, scanStartedAt);
        }
        int[] counts = new int[4]; // vehicles, on-route, registered, missing head
        int sidingCount = simulator.sidings.size();
        simulator.sidings.forEach(siding -> forEachActiveVehicle(siding, vehicle -> {
            counts[0]++;
            if (!vehicle.getIsOnRoute()) {
                VehicleCommandDispatcher.unregister(simulator.dimension, vehicle.getId());
                return;
            }
            counts[1]++;
            var head = vehicle.getHeadPosition();
            if (head == null) {
                counts[3]++;
                return;
            }
            List<String> cars = new ArrayList<>();
            vehicle.vehicleExtraData.immutableVehicleCars.forEach(car -> cars.add(car.getVehicleId()));
            VehicleSnapshot snapshot = new VehicleSnapshot(
                    simulator.dimension, vehicle.getId(), true, vehicle.getReversed(), vehicle.isMoving(),
                    head.x(), head.y(), head.z(), cars, System.nanoTime(), List.of(), Double.NaN);
            VehicleCommandDispatcher.register(vehicle, simulator, snapshot);
            counts[2]++;
        }));
        lastActiveScanDimension = simulator.dimension;
        lastActiveScanSidings = sidingCount;
        lastActiveScanVehicles = counts[0];
        lastActiveScanOnRoute = counts[1];
        lastActiveScanRegistered = counts[2];
        lastActiveScanMissingHead = counts[3];
        lastActiveScanNanos = System.nanoTime();
    }

    public static String activeScanDiagnostics() {
        long scannedAt = lastActiveScanNanos;
        if (scannedAt == 0) return "activeScan=NEVER";
        long ageMs = Math.max(0, System.nanoTime() - scannedAt) / 1_000_000L;
        return "activeScanDimension=" + lastActiveScanDimension
                + " activeScanAgeMs=" + ageMs
                + " sidings=" + lastActiveScanSidings
                + " vehicles=" + lastActiveScanVehicles
                + " onRoute=" + lastActiveScanOnRoute
                + " registered=" + lastActiveScanRegistered
                + " missingHead=" + lastActiveScanMissingHead;
    }

    /**
     * MTR 4.0.5's embedded TSC stores active vehicles in the private
     * Siding.vehicles ObjectArraySet. Read that collection through a cached
     * reflective accessor because no public vehicle iterator is exposed.
     */
    private static void forEachActiveVehicle(Object siding, java.util.function.Consumer<Vehicle> consumer) {
        try {
            Field field = sidingVehiclesField;
            if (field == null) {
                field = siding.getClass().getDeclaredField("vehicles");
                field.setAccessible(true);
                sidingVehiclesField = field;
            }
            Object value = field.get(siding);
            if (value instanceof Iterable<?> vehicles) {
                vehicles.forEach(vehicle -> {
                    if (vehicle instanceof Vehicle mtrVehicle) consumer.accept(mtrVehicle);
                });
            } else {
                Mtr4AtcFabric.LOGGER.warn("Unsupported MTR siding vehicle collection type: {}",
                        value == null ? "null" : value.getClass().getName());
            }
        } catch (ReflectiveOperationException | RuntimeException exception) {
            Mtr4AtcFabric.LOGGER.error("Unable to enumerate active MTR vehicles from siding {}",
                    siding.getClass().getName(), exception);
        }
    }

    /** Must be called on the logical server thread. */
    public static int drainOnServerThread() {
        long now = System.nanoTime();
        VehicleCommandDispatcher.expireTargets(now);
        int drained = HANDOFF.drain(now);
        VehicleSnapshot snapshot;
        while ((snapshot = SERVER_EVENTS.poll()) != null) {
            if (!SERVER_EVENT_GATE.accept(snapshot, now)) continue;
            List<TransponderVolume> terminals =
                    TransponderRegistry.volumes(snapshot.dimension());
            for (TransponderCrossing crossing : CROSSINGS.update(snapshot, terminals)) {
                detectedCrossings.increment();
                VehicleCommandDispatcher.submit(
                        crossing.dimension(), crossing.consistId(), crossing.output().value());
            }
        }
        CROSSINGS.expireStale(now, STALE_AFTER_NANOS);
        return drained;
    }

    public static VehicleSnapshot latest(String dimension, long consistId) {
        return HANDOFF.latest(dimension, consistId);
    }

    public static long droppedSnapshots() { return HANDOFF.droppedCount(); }
    public static long droppedServerEvents() { return droppedServerEvents.sum(); }
    public static long detectedCrossings() { return detectedCrossings.sum(); }

    public static void clear() {
        HANDOFF.clear();
        SERVER_EVENTS.clear();
        CROSSINGS.clear();
        TransponderRegistry.clear();
        SERVER_EVENT_GATE.clear();
        VehicleCommandDispatcher.clear();
        ACTIVE_SCAN_SCHEDULE.clear();
    }
}
