package dev.nestaida.mtr4atc.fabric.tsc;

import org.mtr.core.data.Vehicle;
import org.mtr.core.simulation.Simulator;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Bounded, one-way handoff from the TSC simulation thread to the Minecraft server thread.
 * TSC objects are read only while its own tick is executing; only immutable primitives cross
 * the boundary. Queue overflow is counted and never blocks the simulation thread.
 */
public final class VehicleSnapshotBridge {
    private static final int QUEUE_CAPACITY = 4096;
    private static final long STALE_AFTER_NANOS = 10_000_000_000L;
    private static final ArrayBlockingQueue<VehicleSnapshot> PENDING = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
    private static final ConcurrentHashMap<String, VehicleSnapshot> LATEST = new ConcurrentHashMap<>();
    private static final LongAdder DROPPED = new LongAdder();

    private VehicleSnapshotBridge() {}

    public static void capture(Vehicle vehicle, boolean clientSide) {
        if (clientSide) return;
        Simulator simulator = SimulatorContext.current();
        if (simulator == null) return;

        boolean onRoute = vehicle.getIsOnRoute();
        var head = onRoute ? vehicle.getHeadPosition() : null;
        if (onRoute && head == null) return;

        List<String> cars = new ArrayList<>();
        vehicle.vehicleExtraData.immutableVehicleCars.forEach(car -> cars.add(car.getVehicleId()));

        VehicleSnapshot snapshot = new VehicleSnapshot(
                simulator.dimension,
                vehicle.getId(),
                onRoute,
                vehicle.getReversed(),
                vehicle.isMoving(),
                head == null ? 0 : head.x(),
                head == null ? 0 : head.y(),
                head == null ? 0 : head.z(),
                cars,
                System.nanoTime()
        );
        if (!PENDING.offer(snapshot)) DROPPED.increment();
    }

    /** Must be called only from the logical Minecraft server thread. */
    public static int drainOnServerThread() {
        int drained = 0;
        VehicleSnapshot snapshot;
        while ((snapshot = PENDING.poll()) != null) {
            String key = key(snapshot.dimension(), snapshot.consistId());
            if (snapshot.onRoute()) LATEST.put(key, snapshot);
            else LATEST.remove(key);
            drained++;
        }

        long now = System.nanoTime();
        LATEST.entrySet().removeIf(entry ->
                now - entry.getValue().capturedAtNanos() > STALE_AFTER_NANOS);
        return drained;
    }

    /** Clear cross-thread state when a logical server stops or its world is replaced. */
    public static void clear() {
        PENDING.clear();
        LATEST.clear();
    }

    public static VehicleSnapshot latest(String dimension, long consistId) {
        return LATEST.get(key(dimension, consistId));
    }

    public static long droppedSnapshots() { return DROPPED.sum(); }

    private static String key(String dimension, long consistId) {
        return dimension + "#" + consistId;
    }
}
