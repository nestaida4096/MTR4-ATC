package dev.nestaida.mtr4atc.fabric.tsc;

import dev.nestaida.mtr4atc.common.VehicleSnapshot;
import dev.nestaida.mtr4atc.common.VehicleSnapshotHandoff;
import org.mtr.core.data.Vehicle;
import org.mtr.core.simulation.Simulator;

import java.util.ArrayList;
import java.util.List;

/** Fabric/TSC adapter. Generic queueing and lifecycle semantics live in the common module. */
public final class VehicleSnapshotBridge {
    private static final int QUEUE_CAPACITY = 4096;
    private static final long STALE_AFTER_NANOS = 10_000_000_000L;
    private static final VehicleSnapshotHandoff HANDOFF =
            new VehicleSnapshotHandoff(QUEUE_CAPACITY, STALE_AFTER_NANOS);

    private VehicleSnapshotBridge() {}

    public static void capture(Vehicle vehicle, boolean clientSide) {
        if (clientSide) return;
        Simulator simulator = SimulatorContext.current();
        if (simulator == null) return;

        VehicleCommandDispatcher.register(vehicle, simulator);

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
        HANDOFF.offer(snapshot);
    }

    /** Must be called only from the logical Minecraft server thread. */
    public static int drainOnServerThread() {
        long nowNanos = System.nanoTime();
        VehicleCommandDispatcher.expireTargets(nowNanos);
        return HANDOFF.drain(nowNanos);
    }

    /** Clear cross-thread state when a logical server stops or its world is replaced. */
    public static void clear() {
        HANDOFF.clear();
        VehicleCommandDispatcher.clear();
    }

    public static VehicleSnapshot latest(String dimension, long consistId) {
        return HANDOFF.latest(dimension, consistId);
    }

    public static long droppedSnapshots() {
        return HANDOFF.droppedCount();
    }
}
