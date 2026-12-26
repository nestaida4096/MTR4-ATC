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
    private static final ArrayBlockingQueue<VehicleSnapshot> PENDING = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
    private static final ConcurrentHashMap<String, VehicleSnapshot> LATEST = new ConcurrentHashMap<>();
    private static final LongAdder DROPPED = new LongAdder();

    private VehicleSnapshotBridge() {}

    public static void capture(Vehicle vehicle, boolean clientSide) {
        if (clientSide) return;
        Simulator simulator = SimulatorContext.current();
        if (simulator == null || !vehicle.getIsOnRoute()) return;

        var head = vehicle.getHeadPosition();
        if (head == null) return;

        List<String> cars = new ArrayList<>();
        vehicle.vehicleExtraData.immutableVehicleCars.forEach(car -> cars.add(car.getVehicleId()));

        VehicleSnapshot snapshot = new VehicleSnapshot(
                simulator.dimension,
                vehicle.getId(),
                vehicle.getIsOnRoute(),
                vehicle.getReversed(),
                vehicle.isMoving(),
                head.x(), head.y(), head.z(),
                cars
        );
        if (!PENDING.offer(snapshot)) DROPPED.increment();
    }

    /** Must be called only from the logical Minecraft server thread. */
    public static int drainOnServerThread() {
        int drained = 0;
        VehicleSnapshot snapshot;
        while ((snapshot = PENDING.poll()) != null) {
            LATEST.put(snapshot.dimension() + "#" + snapshot.consistId(), snapshot);
            drained++;
        }
        return drained;
    }

    public static VehicleSnapshot latest(String dimension, long consistId) {
        return LATEST.get(dimension + "#" + consistId);
    }

    public static long droppedSnapshots() { return DROPPED.sum(); }
}
