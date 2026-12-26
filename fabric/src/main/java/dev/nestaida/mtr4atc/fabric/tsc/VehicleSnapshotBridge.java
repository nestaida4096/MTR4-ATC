package dev.nestaida.mtr4atc.fabric.tsc;

import dev.nestaida.mtr4atc.common.TransponderCrossing;
import dev.nestaida.mtr4atc.common.TransponderCrossingTracker;
import dev.nestaida.mtr4atc.common.TransponderVolume;
import dev.nestaida.mtr4atc.common.SectionVolume;
import dev.nestaida.mtr4atc.common.SectionOccupancyTracker;
import dev.nestaida.mtr4atc.common.GroundInterlocking;
import dev.nestaida.mtr4atc.common.Vec3;
import dev.nestaida.mtr4atc.fabric.TrackSectionRegistry;
import dev.nestaida.mtr4atc.common.VehicleSnapshot;
import dev.nestaida.mtr4atc.common.VehicleSnapshotHandoff;
import dev.nestaida.mtr4atc.fabric.TransponderRegistry;
import org.mtr.core.data.Vehicle;
import org.mtr.core.simulation.Simulator;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.LongAdder;

/** Fabric/TSC adapter. World access and crossing evaluation stay on the logical server thread. */
public final class VehicleSnapshotBridge {
    private static final int QUEUE_CAPACITY = 4096;
    private static final long STALE_AFTER_NANOS = 10_000_000_000L;
    private static final VehicleSnapshotHandoff HANDOFF =
            new VehicleSnapshotHandoff(QUEUE_CAPACITY, STALE_AFTER_NANOS);
    private static final ArrayBlockingQueue<VehicleSnapshot> SERVER_EVENTS = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
    private static final TransponderCrossingTracker CROSSINGS = new TransponderCrossingTracker();
    private static final SectionOccupancyTracker OCCUPANCY = new SectionOccupancyTracker();
    private static final GroundInterlocking INTERLOCKING = new GroundInterlocking();
    private static final LongAdder droppedServerEvents = new LongAdder();
    private static final LongAdder detectedCrossings = new LongAdder();

    private VehicleSnapshotBridge() {}

    public static void capture(Vehicle vehicle, boolean clientSide) {
        if (clientSide) return;
        Simulator simulator = SimulatorContext.current();
        if (simulator == null) return;

        boolean onRoute = vehicle.getIsOnRoute();
        var head = onRoute ? vehicle.getHeadPosition() : null;
        if (onRoute && head == null) return;
        if (onRoute) VehicleCommandDispatcher.register(vehicle, simulator);
        else VehicleCommandDispatcher.unregister(simulator.dimension, vehicle.getId());

        List<String> cars = new ArrayList<>();
        vehicle.vehicleExtraData.immutableVehicleCars.forEach(car -> cars.add(car.getVehicleId()));
        List<Vec3> footprint = new ArrayList<>();
        vehicle.getVehicleCarsAndPositions().forEach(carAndPositions -> carAndPositions.right().forEach(bogiePair -> {
            var first = bogiePair.left(); var second = bogiePair.right();
            footprint.add(new Vec3(first.x(), first.y(), first.z()));
            footprint.add(new Vec3(second.x(), second.y(), second.z()));
        }));

        VehicleSnapshot snapshot = new VehicleSnapshot(
                simulator.dimension, vehicle.getId(), onRoute, vehicle.getReversed(), vehicle.isMoving(),
                head == null ? 0 : head.x(), head == null ? 0 : head.y(), head == null ? 0 : head.z(),
                cars, System.nanoTime(), footprint);
        HANDOFF.offer(snapshot);
        if (!SERVER_EVENTS.offer(snapshot)) droppedServerEvents.increment();
    }

    /** Must be called only from the logical Minecraft server thread. */
    public static int drainOnServerThread() {
        long nowNanos = System.nanoTime();
        VehicleCommandDispatcher.expireTargets(nowNanos);
        int drained = HANDOFF.drain(nowNanos);
        VehicleSnapshot snapshot;
        while ((snapshot = SERVER_EVENTS.poll()) != null) {
            List<TransponderVolume> volumes = TransponderRegistry.volumes(snapshot.dimension());
            List<SectionVolume> sectionVolumes = TrackSectionRegistry.volumes(snapshot.dimension());
            for (SectionVolume volume : sectionVolumes) INTERLOCKING.register(volume.sectionId());
            OCCUPANCY.update(snapshot, sectionVolumes, INTERLOCKING);
            for (TransponderCrossing crossing : CROSSINGS.update(snapshot, volumes)) {
                detectedCrossings.increment();
                VehicleCommandDispatcher.submit(crossing.dimension(), crossing.consistId(), crossing.output().value());
            }
        }
        CROSSINGS.expireStale(nowNanos, STALE_AFTER_NANOS);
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
        TrackSectionRegistry.clear();
        OCCUPANCY.clear();
        VehicleCommandDispatcher.clear();
    }
}
