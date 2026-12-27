package dev.nestaida.mtr4atc.fabric.tsc;

import dev.nestaida.mtr4atc.common.*;
import dev.nestaida.mtr4atc.fabric.Mtr4AtcFabric;
import dev.nestaida.mtr4atc.fabric.RouteConfigStore;
import dev.nestaida.mtr4atc.fabric.TrackSectionRegistry;
import dev.nestaida.mtr4atc.fabric.TransponderRegistry;
import org.mtr.core.data.Vehicle;
import org.mtr.core.simulation.Simulator;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/** Fabric/TSC adapter. World access and crossing evaluation stay on the logical server thread. */
public final class VehicleSnapshotBridge {
    private static final int QUEUE_CAPACITY = 4096;
    private static final long STALE_AFTER_NANOS = 10_000_000_000L;
    private static final VehicleSnapshotHandoff HANDOFF = new VehicleSnapshotHandoff(QUEUE_CAPACITY, STALE_AFTER_NANOS);
    private static final ArrayBlockingQueue<VehicleSnapshot> SERVER_EVENTS = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
    private static final TransponderCrossingTracker CROSSINGS = new TransponderCrossingTracker();
    private static final Map<String, GroundState> GROUND = new HashMap<>();
    private static final VehicleSnapshotEventGate SERVER_EVENT_GATE = new VehicleSnapshotEventGate(STALE_AFTER_NANOS);
    private static final List<RouteConfigStore.RouteConfig> PENDING_ROUTES = new ArrayList<>();
    private static final Set<String> DEGRADED_DIMENSIONS = ConcurrentHashMap.newKeySet();
    private static final LongAdder droppedServerEvents = new LongAdder(), detectedCrossings = new LongAdder();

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
        vehicle.getVehicleCarsAndPositions().forEach(carAndPositions ->
                carAndPositions.right().forEach(pair -> {
                    var first = pair.left();
                    var second = pair.right();
                    footprint.add(new Vec3(first.x(), first.y(), first.z()));
                    footprint.add(new Vec3(second.x(), second.y(), second.z()));
                }));
        VehicleSnapshot snapshot = new VehicleSnapshot(simulator.dimension, vehicle.getId(), onRoute,
                vehicle.getReversed(), vehicle.isMoving(), head == null ? 0 : head.x(),
                head == null ? 0 : head.y(), head == null ? 0 : head.z(),
                cars, System.nanoTime(), footprint);
        HANDOFF.offer(snapshot);
        if (!SERVER_EVENTS.offer(snapshot)) {
            droppedServerEvents.increment();
            degradeTelemetry(simulator.dimension, "server vehicle event queue overflow");
        }
    }

    public static int drainOnServerThread() {
        activatePendingRoutes();
        long now = System.nanoTime();
        VehicleCommandDispatcher.expireTargets(now);
        int drained = HANDOFF.drain(now);
        VehicleSnapshot snapshot;
        while ((snapshot = SERVER_EVENTS.poll()) != null) {
            String dimension = snapshot.dimension();
            if (!SERVER_EVENT_GATE.accept(snapshot, now)) {
                // A stale or out-of-order event must never clear occupancy or release a reservation.
                if (now - snapshot.capturedAtNanos() > STALE_AFTER_NANOS)
                    degradeTelemetry(snapshot.dimension(), "stale vehicle telemetry");
                continue;
            }
            List<TransponderVolume> transponders = new ArrayList<>(TransponderRegistry.volumes(dimension));
            List<SectionVolume> blockSections = TrackSectionRegistry.volumes(dimension);
            GroundState ground = GROUND.computeIfAbsent(dimension, ignored -> new GroundState());

            Set<BlockSectionId> loadedBlockIds = new HashSet<>();
            for (SectionVolume volume : blockSections) {
                ground.interlocking.register(volume.sectionId());
                loadedBlockIds.add(volume.sectionId());
                ground.knownSections.add(volume.sectionId());
            }
            for (BlockSectionId id : ground.knownSections)
                ground.interlocking.setAvailable(id, loadedBlockIds.contains(id));

            ground.blockOccupancy.update(snapshot, blockSections, ground.interlocking);
            RailGraphSnapshot graph = TscRailGraphBridge.snapshot(dimension).orElse(null);
            transponders.addAll(RailGraphSectionRuntime.update(snapshot, graph, ground.interlocking,
                    ground.routes, ground.graphOccupancy));
            RailGraphSectionRuntime.availableSectionIds(dimension).forEach(id -> {
                BlockSectionId sectionId = new BlockSectionId(id);
                ground.interlocking.register(sectionId);
                ground.knownSections.add(sectionId);
            });

            Set<BlockSectionId> occupied = new HashSet<>(ground.blockOccupancy.occupiedSectionsFor(snapshot));
            occupied.addAll(ground.graphOccupancy.occupiedSectionsFor(snapshot));
            ground.routes.onSnapshot(dimension, snapshot.consistId(), occupied);

            for (TransponderCrossing crossing : CROSSINGS.update(snapshot, transponders)) {
                detectedCrossings.increment();
                Integer mapped = ground.routes.crossing(crossing.transponderId(),
                        crossing.dimension(), crossing.consistId());
                VehicleCommandDispatcher.submit(crossing.dimension(), crossing.consistId(),
                        mapped == null ? crossing.output().value() : mapped);
            }
        }
        CROSSINGS.expireStale(now, STALE_AFTER_NANOS);
        for (Map.Entry<String, GroundState> entry : GROUND.entrySet()) {
            if (!DEGRADED_DIMENSIONS.contains(entry.getKey())) continue;
            for (BlockSectionId section : entry.getValue().knownSections)
                entry.getValue().interlocking.setAvailable(section, false);
        }
        return drained;
    }

    public static void queueRouteConfigs(List<RouteConfigStore.RouteConfig> configs) {
        PENDING_ROUTES.clear();
        RailGraphSectionRuntime.clearCustomRouteOverrides();
        for (RouteConfigStore.RouteConfig config : configs) {
            RailGraphSectionRuntime.setCustomRouteOverride(config.dimension, config.transponderId, true);
            if (config.isEnabled()) PENDING_ROUTES.add(config);
        }
    }

    public static void queueRouteConfig(RouteConfigStore.RouteConfig config) {
        PENDING_ROUTES.removeIf(existing -> existing.dimension.equals(config.dimension)
                && existing.routeId.equals(config.routeId));
        RailGraphSectionRuntime.setCustomRouteOverride(config.dimension, config.transponderId, true);
        if (config.isEnabled()) PENDING_ROUTES.add(config);
    }

    public static void activatePendingRoutes() {
        Iterator<RouteConfigStore.RouteConfig> iterator = PENDING_ROUTES.iterator();
        while (iterator.hasNext()) {
            RouteConfigStore.RouteConfig config = iterator.next();
            if (!config.isEnabled()) { iterator.remove(); continue; }
            try {
                configureRoute(config.dimension, config.transponderId, config.routeId,
                        new HashSet<>(config.sections.stream().map(BlockSectionId::new).toList()),
                        Set.copyOf(config.conflicts), new BlockSectionId(config.protectedSection),
                        config.nextSection == null ? null : new BlockSectionId(config.nextSection),
                        new SignalOutputTable(Map.of(
                                SignalAspect.STOP, new SignalValue(config.stop),
                                SignalAspect.CAUTION, new SignalValue(config.caution),
                                SignalAspect.PROCEED, new SignalValue(config.proceed))));
                iterator.remove();
                Mtr4AtcFabric.LOGGER.info("Activated persisted ATC route {} for transponder {}",
                        config.routeId, config.transponderId);
            } catch (IllegalArgumentException exception) {
                String message = exception.getMessage() == null ? "" : exception.getMessage();
                if (message.startsWith("No loaded transponder")
                        || message.startsWith("Track section markers must be loaded")) continue;
                iterator.remove();
                Mtr4AtcFabric.LOGGER.error("Discarding invalid persisted ATC route {}", config.routeId, exception);
            }
        }
    }

    public static boolean isRouteConfigured(String dimension, String routeId) {
        GroundState ground = GROUND.get(dimension);
        return ground != null && ground.routes.isConfigured(routeId);
    }

    public static boolean isRouteActive(String dimension, String routeId) {
        GroundState ground = GROUND.get(dimension);
        return ground != null && ground.routes.isActive(routeId);
    }

    public static boolean isTelemetryDegraded(String dimension) {
        return DEGRADED_DIMENSIONS.contains(dimension);
    }

    private static void degradeTelemetry(String dimension, String reason) {
        if (DEGRADED_DIMENSIONS.add(dimension))
            Mtr4AtcFabric.LOGGER.error("ATC fail-closed in {}: {}; restart is required after resolving the telemetry problem",
                    dimension, reason);
    }

    public static boolean isGraphSectionBusy(String dimension, String sectionId) {
        if (DEGRADED_DIMENSIONS.contains(dimension) || !SERVER_EVENTS.isEmpty() || HANDOFF.pendingCount() > 0) return true;
        GroundState ground = GROUND.get(dimension);
        if (ground == null) return false;
        try {
            GroundBlockSection state = ground.interlocking.get(new BlockSectionId(sectionId));
            return state.occupied() || state.state() == BlockSectionState.RESERVED;
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    public static void removeRoute(String dimension, String routeId) {
        PENDING_ROUTES.removeIf(config -> config.dimension.equals(dimension) && config.routeId.equals(routeId));
        GroundState ground = GROUND.get(dimension);
        if (ground != null) ground.routes.unregister(routeId);
    }

    public static void configureRoute(String dimension, String transponderId, String routeId,
            Set<BlockSectionId> routeSections, Set<String> conflicts, BlockSectionId protectedSection,
            BlockSectionId nextSection, SignalOutputTable outputs) {
        if (DEGRADED_DIMENSIONS.contains(dimension))
            throw new IllegalArgumentException("ATC is fail-closed because vehicle telemetry was lost or became stale; restart the server after resolving the telemetry issue.");
        GroundState ground = GROUND.computeIfAbsent(dimension, ignored -> new GroundState());
        Set<BlockSectionId> loaded = new HashSet<>();
        for (SectionVolume volume : TrackSectionRegistry.volumes(dimension)) {
            ground.interlocking.register(volume.sectionId());
            loaded.add(volume.sectionId());
            ground.knownSections.add(volume.sectionId());
        }
        Set<BlockSectionId> required = new HashSet<>(routeSections);
        required.add(protectedSection);
        if (nextSection != null) required.add(nextSection);
        for (BlockSectionId id : required) {
            ground.interlocking.register(id);
            ground.knownSections.add(id);
        }
        Set<String> graphAvailable = RailGraphSectionRuntime.availableSectionIds(dimension);
        for (BlockSectionId id : ground.knownSections)
            ground.interlocking.setAvailable(id, loaded.contains(id) || graphAvailable.contains(id.value()));
        RailGraphSectionRuntime.setCustomRouteOverride(dimension, transponderId, true);
        RailGraphSectionRuntime.prepareCustomRoute(dimension, transponderId, ground.routes);
        ground.routes.register(transponderId, new GroundRoute(routeId, routeSections, conflicts),
                protectedSection, nextSection, outputs);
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
        GROUND.clear();
        DEGRADED_DIMENSIONS.clear();
        SERVER_EVENT_GATE.clear();
        PENDING_ROUTES.clear();
        RailGraphSectionRuntime.clear();
        TscRailGraphBridge.clear();
        VehicleCommandDispatcher.clear();
    }

    private static final class GroundState {
        private final GroundInterlocking interlocking = new GroundInterlocking();
        private final SectionOccupancyTracker blockOccupancy = new SectionOccupancyTracker();
        private final RailGraphSectionOccupancyTracker graphOccupancy = new RailGraphSectionOccupancyTracker();
        private final GroundRouteSignalRuntime routes = new GroundRouteSignalRuntime(interlocking);
        private final Set<BlockSectionId> knownSections = new HashSet<>();
    }
}
