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
    private static final Map<String, CachedGeometry> GEOMETRIES = new ConcurrentHashMap<>();
    private static final Map<String, Set<BlockSectionId>> KNOWN_SECTION_IDS = new ConcurrentHashMap<>();
    private static final Map<String, String> ROUTE_SIGNATURES = new ConcurrentHashMap<>();
    private static final Map<String, BlockSectionId> GRAPH_ROUTE_SECTIONS = new ConcurrentHashMap<>();
    private static final Map<String, Set<String>> GRAPH_ROUTES_BY_DIMENSION = new ConcurrentHashMap<>();
    private static final Set<String> ORPHANED_GRAPH_ROUTES = ConcurrentHashMap.newKeySet();
    private static final Set<String> CUSTOM_ROUTE_OVERRIDES = ConcurrentHashMap.newKeySet();
    private static final Set<String> DISABLED_GENERATED_ROUTES = ConcurrentHashMap.newKeySet();
    private static final Set<String> SELECTED_GENERATED_ROUTES = ConcurrentHashMap.newKeySet();
    private static final Map<String, List<GeneratedRoutePlanner.GeneratedRoute>> GENERATED_ROUTES = new ConcurrentHashMap<>();
    private static final Map<String, Long> GENERATED_ROUTE_REVISIONS = new ConcurrentHashMap<>();

    private RailGraphSectionRuntime() {}

    public static List<TransponderVolume> update(VehicleSnapshot snapshot, RailGraphSnapshot graph,
            GroundInterlocking interlocking, GroundRouteSignalRuntime routes,
            RailGraphSectionOccupancyTracker occupancy) {
        String dimension = snapshot.dimension();
        CachedStore store = loadStore(dimension);
        CachedGeometry cachedGeometry = geometryFor(dimension, graph, store);
        List<RailGraphSectionOccupancyTracker.SectionGeometry> geometries = cachedGeometry.geometries;
        Map<String, RailGraphSectionOccupancyTracker.SectionGeometry> byId = cachedGeometry.byId;

        occupancy.update(snapshot, geometries, interlocking);
        Set<BlockSectionId> currentIds = new HashSet<>();
        geometries.forEach(geometry -> currentIds.add(geometry.sectionId()));
        Set<BlockSectionId> previousIds = KNOWN_SECTION_IDS.put(dimension, Set.copyOf(currentIds));
        if (previousIds != null) {
            for (BlockSectionId removed : previousIds) {
                if (!currentIds.contains(removed)) interlocking.setAvailable(removed, false);
            }
        }
        if (graph == null || !dimension.equals(graph.dimension())) {
            GENERATED_ROUTES.remove(dimension);
            GENERATED_ROUTE_REVISIONS.remove(dimension);
            for (RailGraphSectionOccupancyTracker.SectionGeometry section : geometries) {
                if (section.available()) interlocking.setAvailable(section.sectionId(), false);
            }
            return List.of();
        }

        Map<RailEdgeId, String> sectionByEdge = cachedGeometry.sectionByEdge;

        List<TransponderVolume> virtualTransponders = new ArrayList<>();
        Set<String> currentGraphRouteIds = new HashSet<>();
        Map<String, RailGraphSectionStore.EntryAnchor> anchorsById = new HashMap<>();
        List<GeneratedRoutePlanner.SectionInput> routeSections = new ArrayList<>();
        for (RailGraphSectionStore.Section stored : store.sections) {
            if (!dimension.equals(stored.dimension)) continue;
            Set<RailEdgeId> selectedEdges = new HashSet<>();
            for (String value : stored.edges) selectedEdges.add(RailEdgeId.parse(value));
            List<GeneratedRoutePlanner.EntryInput> entries = new ArrayList<>();
            boolean routeSectionEnabled = stored.enabled;
            if (stored.enabled) {
                RailGraphSectionOccupancyTracker.SectionGeometry sectionGeometry = byId.get(stored.sectionId);
                routeSectionEnabled = sectionGeometry != null && sectionGeometry.available();
                if (routeSectionEnabled && stored.entryAnchors != null) {
                    for (RailGraphSectionStore.EntryAnchor anchor : stored.entryAnchors) {
                        RailNodeId node = new RailNodeId(anchor.x, anchor.y, anchor.z);
                        if (anchor.approachEdge == null || anchor.approachEdge.isBlank()) continue;
                        RailEdgeId approachEdge = RailEdgeId.parse(anchor.approachEdge);
                        if (!graph.nodes().contains(node) || !graph.connectedEdges(node).contains(approachEdge)) continue;
                        entries.add(new GeneratedRoutePlanner.EntryInput(anchor.transponderId, node, approachEdge));
                        anchorsById.put(anchor.transponderId, anchor);
                    }
                }
            }
            routeSections.add(new GeneratedRoutePlanner.SectionInput(stored.sectionId, routeSectionEnabled, selectedEdges, entries));
        }

        final List<GeneratedRoutePlanner.GeneratedRoute> generatedRoutes;
        try {
            generatedRoutes = GeneratedRoutePlanner.generate(graph, routeSections);
            GENERATED_ROUTES.put(dimension, generatedRoutes);
            GENERATED_ROUTE_REVISIONS.put(dimension, graph.revision());
        } catch (IllegalArgumentException exception) {
            GENERATED_ROUTES.put(dimension, List.of());
            GENERATED_ROUTE_REVISIONS.put(dimension, graph.revision());
            for (RailGraphSectionOccupancyTracker.SectionGeometry section : geometries) {
                if (section.available()) interlocking.setAvailable(section.sectionId(), false);
            }
            Mtr4AtcFabric.LOGGER.warn("Automatic route generation failed closed for {}: {}", dimension, exception.getMessage());
            return List.of();
        }

        for (GeneratedRoutePlanner.GeneratedRoute generated : generatedRoutes) {
            RailGraphSectionStore.EntryAnchor anchor = anchorsById.get(generated.entryId());
            if (anchor == null) continue;
            String firstSectionId = generated.sectionIds().get(0);
            RailGraphSectionStore.Section stored = store.sections.stream()
                    .filter(section -> section.sectionId.equals(firstSectionId) && dimension.equals(section.dimension))
                    .findFirst().orElse(null);
            if (stored == null) continue;
            Set<RailEdgeId> selectedEdges = new HashSet<>();
            for (String value : stored.edges) selectedEdges.add(RailEdgeId.parse(value));
            Vec3 approach = externalApproachPoint(graph, selectedEdges,
                    generated.entryNode(), generated.approachEdge().value());
            if (approach == null) continue;

            String routeId = generated.id();
            String transponderId = generated.transponderId();
            currentGraphRouteIds.add(routeId);
            BlockSectionId protectedSection = new BlockSectionId(firstSectionId);
            GRAPH_ROUTE_SECTIONS.put(routeId, protectedSection);
            if (isGeneratedRouteDisabled(dimension, routeId)) {
                if (routes.isActive(routeId)) {
                    interlocking.setAvailable(protectedSection, false);
                    continue;
                }
                if (routes.isConfigured(routeId)) routes.unregister(routeId);
                ROUTE_SIGNATURES.remove(routeId);
                continue;
            }
            Set<BlockSectionId> reservedSections = new HashSet<>();
            for (String sectionId : generated.sectionIds()) reservedSections.add(new BlockSectionId(sectionId));
            String routeSignature = String.join(">", generated.sectionIds()) + "|" + generated.transitions()
                    + "|exit=" + generated.exitNode() + "|lookahead=" + generated.lookAheadSection();
            boolean configured = routes.isConfigured(routeId);
            String previousSignature = ROUTE_SIGNATURES.get(routeId);
            if (configured && previousSignature != null && !previousSignature.equals(routeSignature)) {
                if (routes.isActive(routeId)) {
                    interlocking.setAvailable(protectedSection, false);
                    continue;
                }
                routes.unregister(routeId);
                configured = false;
            }
            if (!configured) {
                try {
                    BlockSectionId lookAhead = generated.lookAheadSection() == null
                            ? null : new BlockSectionId(generated.lookAheadSection());
                    routes.register(transponderId,
                            new GroundRoute(routeId, reservedSections, generated.conflictingRouteIds()),
                            protectedSection, lookAhead,
                            new SignalOutputTable(Map.of(
                                    SignalAspect.STOP, new SignalValue(0),
                                    SignalAspect.CAUTION, new SignalValue(1),
                                    SignalAspect.PROCEED, new SignalValue(2))));
                    ROUTE_SIGNATURES.put(routeId, routeSignature);
                } catch (IllegalArgumentException exception) {
                    Mtr4AtcFabric.LOGGER.warn("Could not activate generated route {}: {}", routeId, exception.getMessage());
                    for (BlockSectionId sectionId : reservedSections) interlocking.setAvailable(sectionId, false);
                    continue;
                }
            } else {
                ROUTE_SIGNATURES.putIfAbsent(routeId, routeSignature);
            }

            double radius = 0.8;
            double directionX = generated.entryNode().x() - approach.x();
            double directionY = generated.entryNode().y() - approach.y();
            double directionZ = generated.entryNode().z() - approach.z();
            virtualTransponders.add(new TransponderVolume(dimension, transponderId,
                    approach.x() - radius, approach.y() - radius, approach.z() - radius,
                    approach.x() + radius, approach.y() + radius, approach.z() + radius,
                    new SignalValue(0), directionX, directionY, directionZ, true));
        }
        Set<String> previousGraphRoutes = GRAPH_ROUTES_BY_DIMENSION.put(dimension, Set.copyOf(currentGraphRouteIds));
        if (previousGraphRoutes != null) {
            for (String removedRoute : previousGraphRoutes) {
                if (currentGraphRouteIds.contains(removedRoute)) continue;
                BlockSectionId section = GRAPH_ROUTE_SECTIONS.get(removedRoute);
                if (routes.isActive(removedRoute)) {
                    if (section != null) interlocking.setAvailable(section, false);
                    ORPHANED_GRAPH_ROUTES.add(removedRoute);
                    continue;
                }
                if (routes.isConfigured(removedRoute)) routes.unregister(removedRoute);
                ROUTE_SIGNATURES.remove(removedRoute);
                GRAPH_ROUTE_SECTIONS.remove(removedRoute);
            }
        }
        for (String orphaned : new HashSet<>(ORPHANED_GRAPH_ROUTES)) {
            if (currentGraphRouteIds.contains(orphaned)) {
                ORPHANED_GRAPH_ROUTES.remove(orphaned);
                continue;
            }
            if (routes.isActive(orphaned)) continue;
            if (routes.isConfigured(orphaned)) routes.unregister(orphaned);
            ROUTE_SIGNATURES.remove(orphaned);
            GRAPH_ROUTE_SECTIONS.remove(orphaned);
            ORPHANED_GRAPH_ROUTES.remove(orphaned);
        }
        return List.copyOf(virtualTransponders);
    }

    public static List<GeneratedRoutePlanner.GeneratedRoute> generatedRoutes(String dimension) {
        RailGraphSnapshot graph = TscRailGraphBridge.snapshot(dimension).orElse(null);
        if (graph == null) {
            GENERATED_ROUTES.remove(dimension);
            GENERATED_ROUTE_REVISIONS.remove(dimension);
            return List.of();
        }
        List<GeneratedRoutePlanner.GeneratedRoute> cached = GENERATED_ROUTES.get(dimension);
        Long cachedRevision = GENERATED_ROUTE_REVISIONS.get(dimension);
        if (cached != null && cachedRevision != null && cachedRevision == graph.revision()) return cached;
        CachedStore store = loadStore(dimension);
        CachedGeometry geometry = geometryFor(dimension, graph, store);
        List<GeneratedRoutePlanner.SectionInput> inputs = new ArrayList<>();
        for (RailGraphSectionStore.Section stored : store.sections) {
            if (!dimension.equals(stored.dimension)) continue;
            Set<RailEdgeId> edges = new HashSet<>();
            for (String value : stored.edges) edges.add(RailEdgeId.parse(value));
            List<GeneratedRoutePlanner.EntryInput> entries = new ArrayList<>();
            if (stored.enabled) {
                RailGraphSectionOccupancyTracker.SectionGeometry section = geometry.byId.get(stored.sectionId);
                if (section == null || !section.available()) return List.of();
                if (stored.entryAnchors != null) {
                    for (RailGraphSectionStore.EntryAnchor anchor : stored.entryAnchors) {
                        if (anchor.approachEdge == null || anchor.approachEdge.isBlank()) continue;
                        RailNodeId node = new RailNodeId(anchor.x, anchor.y, anchor.z);
                        RailEdgeId approach = RailEdgeId.parse(anchor.approachEdge);
                        if (graph.nodes().contains(node) && graph.connectedEdges(node).contains(approach))
                            entries.add(new GeneratedRoutePlanner.EntryInput(anchor.transponderId, node, approach));
                    }
                }
            }
            inputs.add(new GeneratedRoutePlanner.SectionInput(stored.sectionId, stored.enabled, edges, entries));
        }
        try {
            List<GeneratedRoutePlanner.GeneratedRoute> generated = GeneratedRoutePlanner.generate(graph, inputs);
            GENERATED_ROUTES.put(dimension, generated);
            GENERATED_ROUTE_REVISIONS.put(dimension, graph.revision());
            return generated;
        } catch (IllegalArgumentException exception) {
            Mtr4AtcFabric.LOGGER.warn("Cannot preview generated routes for {}: {}", dimension, exception.getMessage());
            GENERATED_ROUTES.put(dimension, List.of());
            GENERATED_ROUTE_REVISIONS.put(dimension, graph.revision());
            return List.of();
        }
    }

    private static boolean sameEntryApproach(GeneratedRoutePlanner.GeneratedRoute left,
                                             GeneratedRoutePlanner.GeneratedRoute right) {
        return left.entryNode().equals(right.entryNode()) && left.approachEdge().equals(right.approachEdge());
    }

    public static boolean isGeneratedRouteDisabled(String dimension, String routeId) {
        if (DISABLED_GENERATED_ROUTES.contains(routeId)) return true;
        List<GeneratedRoutePlanner.GeneratedRoute> all = generatedRoutes(dimension);
        GeneratedRoutePlanner.GeneratedRoute target = all.stream()
                .filter(route -> route.id().equals(routeId)).findFirst().orElse(null);
        if (target == null) return true;
        long alternatives = all.stream().filter(route -> sameEntryApproach(route, target)).count();
        return alternatives > 1 && !SELECTED_GENERATED_ROUTES.contains(routeId);
    }

    public static boolean setGeneratedRouteEnabled(String dimension, String routeId, boolean enabled) {
        List<GeneratedRoutePlanner.GeneratedRoute> all = generatedRoutes(dimension);
        GeneratedRoutePlanner.GeneratedRoute target = all.stream()
                .filter(route -> route.id().equals(routeId)).findFirst().orElse(null);
        if (target == null) return false;
        Set<String> siblings = new HashSet<>();
        all.stream().filter(route -> sameEntryApproach(route, target)).forEach(route -> siblings.add(route.id()));
        if (siblings.size() > 1) {
            if (enabled) {
                SELECTED_GENERATED_ROUTES.removeIf(siblings::contains);
                SELECTED_GENERATED_ROUTES.add(routeId);
                DISABLED_GENERATED_ROUTES.remove(routeId);
            } else {
                SELECTED_GENERATED_ROUTES.remove(routeId);
                DISABLED_GENERATED_ROUTES.add(routeId);
            }
        } else if (enabled) {
            DISABLED_GENERATED_ROUTES.remove(routeId);
        } else {
            DISABLED_GENERATED_ROUTES.add(routeId);
        }
        return true;
    }

    public static Map<String, Vec3> generatedTransponderPositions(String dimension) {
        RailGraphSnapshot graph = TscRailGraphBridge.snapshot(dimension).orElse(null);
        if (graph == null) return Map.of();
        CachedStore store = loadStore(dimension);
        Map<String, Vec3> positions = new HashMap<>();
        for (GeneratedRoutePlanner.GeneratedRoute route : generatedRoutes(dimension)) {
            RailGraphSectionStore.Section section = store.sections.stream()
                    .filter(value -> value.sectionId.equals(route.sectionIds().get(0))
                            && dimension.equals(value.dimension)).findFirst().orElse(null);
            if (section == null || section.entryAnchors == null) continue;
            RailGraphSectionStore.EntryAnchor anchor = section.entryAnchors.stream()
                    .filter(value -> value.transponderId.equals(route.entryId())).findFirst().orElse(null);
            if (anchor == null) continue;
            Set<RailEdgeId> selected = new HashSet<>();
            for (String value : section.edges) selected.add(RailEdgeId.parse(value));
            Vec3 approach = externalApproachPoint(graph, selected, route.entryNode(), route.approachEdge().value());
            if (approach != null) positions.put(route.transponderId(), approach);
        }
        return Map.copyOf(positions);
    }

    public static Map<String, Vec3> generatedTransponderDirections(String dimension) {
        Map<String, Vec3> positions = generatedTransponderPositions(dimension);
        Map<String, Vec3> directions = new HashMap<>();
        for (GeneratedRoutePlanner.GeneratedRoute route : generatedRoutes(dimension)) {
            Vec3 approach = positions.get(route.transponderId());
            if (approach != null) directions.put(route.transponderId(), new Vec3(
                    route.entryNode().x() - approach.x(), route.entryNode().y() - approach.y(),
                    route.entryNode().z() - approach.z()));
        }
        return Map.copyOf(directions);
    }

    public static void prepareCustomRoute(String dimension, String transponderId, GroundRouteSignalRuntime routes) {
        CachedStore store = loadStore(dimension);
        for (RailGraphSectionStore.Section section : store.sections) {
            if (section.entryAnchors == null) continue;
            for (RailGraphSectionStore.EntryAnchor anchor : section.entryAnchors) {
                if (!transponderId.equals(anchor.transponderId)) continue;
                String routeId = routeId(section.sectionId, transponderId);
                if (routes.isActive(routeId))
                    throw new IllegalArgumentException("The automatic graph route currently holds a reservation.");
                if (routes.isConfigured(routeId)) routes.unregister(routeId);
                ROUTE_SIGNATURES.remove(routeId);
                return;
            }
        }
    }

    public static Set<String> availableSectionIds(String dimension) {
        RailGraphSnapshot graph = TscRailGraphBridge.snapshot(dimension).orElse(null);
        CachedGeometry geometry = geometryFor(dimension, graph, loadStore(dimension));
        Set<String> ids = new HashSet<>();
        geometry.geometries.stream().filter(RailGraphSectionOccupancyTracker.SectionGeometry::available)
                .forEach(section -> ids.add(section.sectionId().value()));
        return Set.copyOf(ids);
    }

    public static Map<String, Vec3> graphSectionPositions(String dimension) {
        RailGraphSnapshot graph = TscRailGraphBridge.snapshot(dimension).orElse(null);
        if (graph == null) return Map.of();
        CachedGeometry geometry = geometryFor(dimension, graph, loadStore(dimension));
        Map<String, Vec3> positions = new HashMap<>();
        for (RailGraphSectionOccupancyTracker.SectionGeometry section : geometry.geometries) {
            if (!section.available() || section.edges().isEmpty()) continue;
            List<Vec3> points = section.edges().get(0).geometry();
            if (!points.isEmpty()) positions.put(section.sectionId().value(), points.get(0));
        }
        return Map.copyOf(positions);
    }

    public static List<VirtualEntryPreview> previewEntries(RailGraphSnapshot graph, RailGraphSectionPlan plan) {
        if (graph == null || plan == null || !graph.dimension().equals(plan.dimension())
                || graph.revision() != plan.graphRevision()) return List.of();
        Set<RailEdgeId> selected = new HashSet<>(plan.edges());
        List<VirtualEntryPreview> previews = new ArrayList<>();
        for (RailGraphSectionPlan.EntryAnchor anchor : plan.entryAnchors()) {
            if (anchor.approachEdge() == null) continue;
            Vec3 approach = externalApproachPoint(graph, selected, anchor.node(), anchor.approachEdge().value());
            if (approach == null) continue;
            Vec3 direction = new Vec3(anchor.node().x() - approach.x(),
                    anchor.node().y() - approach.y(), anchor.node().z() - approach.z());
            previews.add(new VirtualEntryPreview(anchor.transponderId(), approach, direction));
        }
        return List.copyOf(previews);
    }

    public record VirtualEntryPreview(String id, Vec3 position, Vec3 direction) {}

    public static Map<String, Vec3> virtualTransponderPositions(String dimension) {
        RailGraphSnapshot graph = TscRailGraphBridge.snapshot(dimension).orElse(null);
        if (graph == null) return Map.of();
        CachedStore store = loadStore(dimension);
        CachedGeometry geometry = geometryFor(dimension, graph, store);
        Map<String, Vec3> positions = new HashMap<>();
        for (RailGraphSectionStore.Section section : store.sections) {
            if (!section.enabled) continue;
            RailGraphSectionOccupancyTracker.SectionGeometry sectionGeometry = geometry.byId.get(section.sectionId);
            if (sectionGeometry == null || !sectionGeometry.available() || section.entryAnchors == null) continue;
            Set<RailEdgeId> selected = new HashSet<>();
            for (String value : section.edges) {
                try { selected.add(RailEdgeId.parse(value)); }
                catch (IllegalArgumentException ignored) { }
            }
            for (RailGraphSectionStore.EntryAnchor anchor : section.entryAnchors) {
                RailNodeId node = new RailNodeId(anchor.x, anchor.y, anchor.z);
                if (!graph.nodes().contains(node)) continue;
                Vec3 approach = externalApproachPoint(graph, selected, node, anchor.approachEdge);
                if (approach != null) positions.put(anchor.transponderId, approach);
            }
        }
        return Map.copyOf(positions);
    }

    public static Map<String, Vec3> virtualTransponderDirections(String dimension) {
        RailGraphSnapshot graph = TscRailGraphBridge.snapshot(dimension).orElse(null);
        if (graph == null) return Map.of();
        CachedStore store = loadStore(dimension);
        CachedGeometry geometry = geometryFor(dimension, graph, store);
        Map<String, Vec3> directions = new HashMap<>();
        for (RailGraphSectionStore.Section section : store.sections) {
            if (!section.enabled || section.entryAnchors == null) continue;
            RailGraphSectionOccupancyTracker.SectionGeometry sectionGeometry = geometry.byId.get(section.sectionId);
            if (sectionGeometry == null || !sectionGeometry.available()) continue;
            Set<RailEdgeId> selected = new HashSet<>();
            for (String value : section.edges) {
                try { selected.add(RailEdgeId.parse(value)); }
                catch (IllegalArgumentException ignored) { }
            }
            for (RailGraphSectionStore.EntryAnchor anchor : section.entryAnchors) {
                RailNodeId node = new RailNodeId(anchor.x, anchor.y, anchor.z);
                Vec3 approach = externalApproachPoint(graph, selected, node, anchor.approachEdge);
                if (approach == null) continue;
                directions.put(anchor.transponderId, new Vec3(anchor.x - approach.x(),
                        anchor.y - approach.y(), anchor.z - approach.z()));
            }
        }
        return Map.copyOf(directions);
    }

    private static BlockSectionId nextSection(RailGraphSnapshot graph, RailGraphSectionStore.Section current,
                                               RailGraphSectionStore.EntryAnchor entry,
                                               Map<RailEdgeId, String> sectionByEdge) {
        if (current.entryAnchors == null) return null;
        Map<String, RailNodeId> uniqueExitNodes = new TreeMap<>();
        for (RailGraphSectionStore.EntryAnchor anchor : current.entryAnchors) {
            if (anchor.x == entry.x && anchor.y == entry.y && anchor.z == entry.z) continue;
            RailNodeId node = new RailNodeId(anchor.x, anchor.y, anchor.z);
            uniqueExitNodes.put(node.value(), node);
        }
        if (uniqueExitNodes.size() != 1) return null;
        RailNodeId exitNode = uniqueExitNodes.values().iterator().next();
        Set<String> nextIds = new HashSet<>();
        for (RailEdgeId edge : graph.connectedEdges(exitNode)) {
            String owner = sectionByEdge.get(edge);
            if (owner != null && !owner.equals(current.sectionId)) nextIds.add(owner);
        }
        return nextIds.size() == 1 ? new BlockSectionId(nextIds.iterator().next()) : null;
    }

    private static Vec3 externalApproachPoint(RailGraphSnapshot graph, Set<RailEdgeId> selected,
                                               RailNodeId boundary, String approachEdgeValue) {
        RailGraphEdge edge;
        if (approachEdgeValue != null && !approachEdgeValue.isBlank()) {
            RailEdgeId approachId;
            try { approachId = RailEdgeId.parse(approachEdgeValue); }
            catch (IllegalArgumentException exception) { return null; }
            if (selected.contains(approachId) || !graph.connectedEdges(boundary).contains(approachId)) return null;
            edge = graph.edge(approachId).orElse(null);
            if (edge == null) return null;
        } else {
            List<RailGraphEdge> external = graph.connectedEdges(boundary).stream()
                    .filter(id -> !selected.contains(id))
                    .map(id -> graph.edge(id).orElse(null))
                    .filter(Objects::nonNull)
                    .toList();
            if (external.size() != 1) return null;
            edge = external.get(0);
        }
        List<Vec3> points = new ArrayList<>(edge.geometry());
        if (points.size() < 2) return null;
        if (!edge.first().equals(boundary)) Collections.reverse(points);
        double length = 0;
        for (int i = 1; i < points.size(); i++) {
            Vec3 a = points.get(i - 1), b = points.get(i);
            length += Math.sqrt(distanceSquared(a, b));
        }
        if (length < 0.25) return null;
        double target = Math.min(4.0, length * 0.75);
        double traversed = 0;
        for (int i = 1; i < points.size(); i++) {
            Vec3 a = points.get(i - 1), b = points.get(i);
            double segment = Math.sqrt(distanceSquared(a, b));
            if (traversed + segment >= target) {
                double t = (target - traversed) / segment;
                return new Vec3(a.x() + (b.x() - a.x()) * t,
                        a.y() + (b.y() - a.y()) * t,
                        a.z() + (b.z() - a.z()) * t);
            }
            traversed += segment;
        }
        return points.get(points.size() - 1);
    }

    private static double distanceSquared(Vec3 a, Vec3 b) {
        double dx = a.x() - b.x(), dy = a.y() - b.y(), dz = a.z() - b.z();
        return dx * dx + dy * dy + dz * dz;
    }

    private static CachedGeometry geometryFor(String dimension, RailGraphSnapshot graph, CachedStore store) {
        long revision = graph == null ? -1 : graph.revision();
        CachedGeometry previous = GEOMETRIES.get(dimension);
        if (previous != null && previous.graphRevision == revision
                && previous.storeLoadedAtNanos == store.loadedAtNanos) return previous;

        List<RailGraphSectionOccupancyTracker.SectionGeometry> geometries = new ArrayList<>();
        Map<String, RailGraphSectionOccupancyTracker.SectionGeometry> byId = new HashMap<>();
        Map<RailEdgeId, String> sectionByEdge = new HashMap<>();
        for (RailGraphSectionStore.Section stored : store.sections) {
            if (!dimension.equals(stored.dimension)) continue;
            List<RailGraphEdge> edges = new ArrayList<>();
            boolean trackable = graph != null && dimension.equals(graph.dimension());
            for (String edgeId : stored.edges) {
                try {
                    RailEdgeId id = RailEdgeId.parse(edgeId);
                    if (stored.enabled) sectionByEdge.put(id, stored.sectionId);
                    if (trackable) {
                        RailGraphEdge edge = graph.edge(id).orElse(null);
                        if (edge == null || edge.geometry().size() < 2) trackable = false;
                        else edges.add(edge);
                    }
                } catch (IllegalArgumentException exception) {
                    trackable = false;
                }
            }
            boolean available = stored.enabled && trackable;
            RailGraphSectionOccupancyTracker.SectionGeometry geometry =
                    new RailGraphSectionOccupancyTracker.SectionGeometry(
                            new BlockSectionId(stored.sectionId), trackable ? edges : List.of(), available, trackable);
            geometries.add(geometry);
            byId.put(stored.sectionId, geometry);
        }
        CachedGeometry updated = new CachedGeometry(revision, store.loadedAtNanos,
                List.copyOf(geometries), Map.copyOf(byId), Map.copyOf(sectionByEdge));
        GEOMETRIES.put(dimension, updated);
        return updated;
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

    public static void setCustomRouteOverride(String dimension, String transponderId, boolean enabled) {
        String key = dimension + "#" + transponderId;
        if (enabled) CUSTOM_ROUTE_OVERRIDES.add(key);
        else CUSTOM_ROUTE_OVERRIDES.remove(key);
    }

    public static void clearCustomRouteOverrides() { CUSTOM_ROUTE_OVERRIDES.clear(); }

    public static void invalidate(String dimension) {
        GENERATED_ROUTES.remove(dimension);
        GENERATED_ROUTE_REVISIONS.remove(dimension);
        STORES.remove(dimension);
        GEOMETRIES.remove(dimension);
    }

    public static void clear() {
        STORES.clear();
        GEOMETRIES.clear();
        KNOWN_SECTION_IDS.clear();
        ROUTE_SIGNATURES.clear();
        GRAPH_ROUTE_SECTIONS.clear();
        GRAPH_ROUTES_BY_DIMENSION.clear();
        ORPHANED_GRAPH_ROUTES.clear();
        CUSTOM_ROUTE_OVERRIDES.clear();
        DISABLED_GENERATED_ROUTES.clear();
        SELECTED_GENERATED_ROUTES.clear();
        GENERATED_ROUTES.clear();
        GENERATED_ROUTE_REVISIONS.clear();
    }

    private record CachedStore(long loadedAtNanos, List<RailGraphSectionStore.Section> sections) {}
    private record CachedGeometry(long graphRevision, long storeLoadedAtNanos,
            List<RailGraphSectionOccupancyTracker.SectionGeometry> geometries,
            Map<String, RailGraphSectionOccupancyTracker.SectionGeometry> byId,
            Map<RailEdgeId, String> sectionByEdge) {}
}
