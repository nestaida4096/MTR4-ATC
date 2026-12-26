package dev.nestaida.mtr4atc.fabric.tsc;

import dev.nestaida.mtr4atc.common.*;
import dev.nestaida.mtr4atc.fabric.Mtr4AtcFabric;
import dev.nestaida.mtr4atc.fabric.RailGraphSectionStore;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Activates graph-defined sections without placing world blocks. Geometry comes only from the
 * TSC snapshot; no world/chunk APIs are used. Missing or stale graph edges make a section unavailable.
 */
public final class RailGraphSectionRuntime {
    private static final long STORE_REFRESH_NANOS = 1_000_000_000L;
    private static final Map<String, CachedStore> STORES = new ConcurrentHashMap<>();
    private static final Map<String, Set<BlockSectionId>> KNOWN_SECTION_IDS = new ConcurrentHashMap<>();

    private RailGraphSectionRuntime() {}

    public static List<TransponderVolume> update(VehicleSnapshot snapshot, RailGraphSnapshot graph,
            GroundInterlocking interlocking, GroundRouteSignalRuntime routes,
            RailGraphSectionOccupancyTracker occupancy) {
        String dimension = snapshot.dimension();
        CachedStore store = loadStore(dimension);
        List<RailGraphSectionOccupancyTracker.SectionGeometry> geometries = new ArrayList<>();
        Map<String, RailGraphSectionOccupancyTracker.SectionGeometry> byId = new HashMap<>();

        for (RailGraphSectionStore.Section stored : store.sections) {
            if (!dimension.equals(stored.dimension)) continue;
            List<RailGraphEdge> edges = new ArrayList<>();
            boolean available = graph != null && dimension.equals(graph.dimension());
            if (available) {
                for (String edgeId : stored.edges) {
                    try {
                        RailGraphEdge edge = graph.edge(RailEdgeId.parse(edgeId)).orElse(null);
                        if (edge == null || edge.geometry().size() < 2) {
                            available = false;
                            break;
                        }
                        edges.add(edge);
                    } catch (IllegalArgumentException exception) {
                        available = false;
                        break;
                    }
                }
            }
            RailGraphSectionOccupancyTracker.SectionGeometry geometry =
                    new RailGraphSectionOccupancyTracker.SectionGeometry(
                            new BlockSectionId(stored.sectionId), available ? edges : List.of(), available);
            geometries.add(geometry);
            byId.put(stored.sectionId, geometry);
        }

        occupancy.update(snapshot, geometries, interlocking);
        Set<BlockSectionId> currentIds = new HashSet<>();
        geometries.forEach(geometry -> currentIds.add(geometry.sectionId()));
        Set<BlockSectionId> previousIds = KNOWN_SECTION_IDS.put(dimension, Set.copyOf(currentIds));
        if (previousIds != null) {
            for (BlockSectionId removed : previousIds) {
                if (!currentIds.contains(removed)) interlocking.setAvailable(removed, false);
            }
        }
        if (graph == null || !dimension.equals(graph.dimension())) return List.of();

        List<TransponderVolume> virtualTransponders = new ArrayList<>();
        for (RailGraphSectionStore.Section stored : store.sections) {
            if (!dimension.equals(stored.dimension)) continue;
            RailGraphSectionOccupancyTracker.SectionGeometry geometry = byId.get(stored.sectionId);
            if (geometry == null || !geometry.available() || stored.entryAnchors == null) continue;
            BlockSectionId sectionId = geometry.sectionId();
            for (RailGraphSectionStore.EntryAnchor anchor : stored.entryAnchors) {
                RailNodeId node = new RailNodeId(anchor.x, anchor.y, anchor.z);
                if (!graph.nodes().contains(node)) continue;
                String routeId = routeId(stored.sectionId, anchor.transponderId);
                if (!routes.isConfigured(routeId)) {
                    try {
                        routes.register(anchor.transponderId,
                                new GroundRoute(routeId, Set.of(sectionId), Set.of()),
                                sectionId, null,
                                new SignalOutputTable(Map.of(
                                        SignalAspect.STOP, new SignalValue(0),
                                        SignalAspect.CAUTION, new SignalValue(1),
                                        SignalAspect.PROCEED, new SignalValue(2))));
                    } catch (IllegalArgumentException exception) {
                        Mtr4AtcFabric.LOGGER.warn("Could not activate graph ATC entry {}: {}",
                                anchor.transponderId, exception.getMessage());
                        continue;
                    }
                }
                Vec3 center = node.center();
                double radius = anchor.externalConnections > 1 ? 1.25 : 0.9;
                virtualTransponders.add(new TransponderVolume(dimension, anchor.transponderId,
                        center.x() - radius, center.y() - radius, center.z() - radius,
                        center.x() + radius, center.y() + radius, center.z() + radius,
                        new SignalValue(0)));
            }
        }
        return List.copyOf(virtualTransponders);
    }

    private static String routeId(String sectionId, String transponderId) {
        return "graph-" + sectionId + "-" + transponderId;
    }

    private static CachedStore loadStore(String dimension) {
        long now = System.nanoTime();
        CachedStore previous = STORES.get(dimension);
        if (previous != null && now - previous.loadedAtNanos < STORE_REFRESH_NANOS) return previous;
        try {
            List<RailGraphSectionStore.Section> sections = RailGraphSectionStore.load().stream()
                    .filter(section -> dimension.equals(section.dimension))
                    .toList();
            CachedStore updated = new CachedStore(now, sections);
            STORES.put(dimension, updated);
            return updated;
        } catch (IOException exception) {
            Mtr4AtcFabric.LOGGER.error("Graph ATC section store is unavailable for {}", dimension, exception);
            CachedStore unavailable = new CachedStore(now, List.of());
            STORES.put(dimension, unavailable);
            return unavailable;
        }
    }

    public static void clear() { STORES.clear(); KNOWN_SECTION_IDS.clear(); }

    private record CachedStore(long loadedAtNanos, List<RailGraphSectionStore.Section> sections) {}
}
