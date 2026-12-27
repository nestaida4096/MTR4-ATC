package dev.nestaida.mtr4atc.fabric;

import dev.nestaida.mtr4atc.fabric.tsc.VehicleSnapshotBridge;
import dev.nestaida.mtr4atc.fabric.tsc.TscRailGraphBridge;
import dev.nestaida.mtr4atc.common.RailEdgeId;
import dev.nestaida.mtr4atc.common.RailGraphEdge;
import dev.nestaida.mtr4atc.common.RailGraphSectionPlan;
import dev.nestaida.mtr4atc.common.RailGraphSectionPlanner;
import dev.nestaida.mtr4atc.common.RailGraphSnapshot;
import dev.nestaida.mtr4atc.common.RailNodeId;
import dev.nestaida.mtr4atc.common.SectionVolume;
import dev.nestaida.mtr4atc.common.TransponderVolume;
import dev.nestaida.mtr4atc.common.Vec3;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Permission-checked, server-authoritative configuration protocol for the operator GUI. */
public final class AtcConfigurationNetworking {
    public static final Identifier REQUEST = Mtr4AtcFabric.id("config_request");
    public static final Identifier RESPONSE = Mtr4AtcFabric.id("config_response");
    private static final int MAX_SELECTIONS = 128;

    private AtcConfigurationNetworking() {}

    public static void register() {
        ServerPlayNetworking.registerGlobalReceiver(REQUEST, (server, player, handler, buf, responseSender) -> {
            int action = buf.readVarInt();
            String oldRouteId = action == 1 || action == 2 || action == 3 ? buf.readString(128) : "";
            boolean enabled = action == 3 && buf.readBoolean();
            List<BlockPos> sectionMarkers = new ArrayList<>();
            List<String> routeSectionIds = new ArrayList<>();
            List<String> conflicts = new ArrayList<>();
            List<String> sectionOperationIds = new ArrayList<>();
            List<String> operationEdges = new ArrayList<>();
            String transponderId = "", protectedSectionId = "", nextSectionId = null, sectionLabel = "";
            int sectionOperation = -1;
            boolean sectionEnabled = false;
            long graphRevision = -1;
            double pageCenterX = player.getX(), pageCenterZ = player.getZ(), pageRadius = 4096;
            if (action == 9) {
                // Fit-to-network overview; the client receives a bounded sample of the full graph.
            }
            if (action == 6) {
                pageCenterX = buf.readDouble();
                pageCenterZ = buf.readDouble();
                pageRadius = buf.readDouble();
                if (!Double.isFinite(pageCenterX) || !Double.isFinite(pageCenterZ)
                        || !Double.isFinite(pageRadius) || pageRadius < 64 || pageRadius > 4096)
                    throw new IllegalArgumentException("Invalid graph page bounds");
            }
            if (action == 5 || action == 8) {
                graphRevision = buf.readLong();
                int edgeCount = bounded(buf.readVarInt(), 1, 8192, "graph edge count");
                for (int i = 0; i < edgeCount; i++) conflicts.add(buf.readString(256));
                if (action == 8) {
                    pageCenterX = buf.readDouble();
                    pageCenterZ = buf.readDouble();
                    pageRadius = buf.readDouble();
                    if (!Double.isFinite(pageCenterX) || !Double.isFinite(pageCenterZ)
                            || !Double.isFinite(pageRadius) || pageRadius < 64 || pageRadius > 4096)
                        throw new IllegalArgumentException("Invalid preview viewport bounds");
                    oldRouteId = buf.readString(128);
                    sectionEnabled = buf.readBoolean();
                }
            }
            if (action == 4) {
                int markerCount = bounded(buf.readVarInt(), 2, MAX_SELECTIONS, "group marker count");
                for (int i = 0; i < markerCount; i++) sectionMarkers.add(buf.readBlockPos());
            }
            if (action == 10) {
                graphRevision = buf.readLong();
                int count = bounded(buf.readVarInt(), 2, 128, "merge preview section count");
                for (int i = 0; i < count; i++) sectionOperationIds.add(buf.readString(128));
                pageCenterX = buf.readDouble();
                pageCenterZ = buf.readDouble();
                pageRadius = buf.readDouble();
                if (!Double.isFinite(pageCenterX) || !Double.isFinite(pageCenterZ)
                        || !Double.isFinite(pageRadius) || pageRadius < 64 || pageRadius > 4096)
                    throw new IllegalArgumentException("Invalid merge preview viewport bounds");
                sectionEnabled = buf.readBoolean();
            }
            if (action == 7) {
                sectionOperation = bounded(buf.readVarInt(), 0, 6, "section operation");
                int idCount = bounded(buf.readVarInt(), 1, 128, "section operation ID count");
                for (int i = 0; i < idCount; i++) sectionOperationIds.add(buf.readString(128));
                if (sectionOperation == 0) {
                    sectionEnabled = buf.readBoolean();
                    graphRevision = buf.readLong();
                }
                if (sectionOperation == 3 || sectionOperation == 4 || sectionOperation == 5)
                    graphRevision = buf.readLong();
                if (sectionOperation == 3 || sectionOperation == 4) {
                    int edgeCount = bounded(buf.readVarInt(), 1, 8192, "section operation edge count");
                    for (int i = 0; i < edgeCount; i++) operationEdges.add(buf.readString(256));
                }
                if (sectionOperation == 6) sectionLabel = buf.readString(48);
            }
            if (action == 1) {
                transponderId = buf.readString(128);
                int sectionCount = bounded(buf.readVarInt(), 1, MAX_SELECTIONS, "section count");
                for (int i = 0; i < sectionCount; i++) routeSectionIds.add(buf.readString(128));
                protectedSectionId = buf.readString(128);
                if (buf.readBoolean()) nextSectionId = buf.readString(128);
                int conflictCount = bounded(buf.readVarInt(), 0, MAX_SELECTIONS, "conflict count");
                for (int i = 0; i < conflictCount; i++) conflicts.add(buf.readString(128));
            }
            String finalOldRouteId = oldRouteId;
            long finalGraphRevision = graphRevision;
            double finalPageCenterX = pageCenterX, finalPageCenterZ = pageCenterZ, finalPageRadius = pageRadius;
            String finalTransponderId = transponderId, finalProtectedId = protectedSectionId, finalNextId = nextSectionId;
            int finalSectionOperation = sectionOperation;
            boolean finalSectionEnabled = sectionEnabled;
            String finalSectionLabel = sectionLabel;
            server.execute(() -> handle(player, action, finalOldRouteId, enabled, finalTransponderId,
                    routeSectionIds, finalProtectedId, finalNextId, sectionMarkers, conflicts, finalGraphRevision,
                    finalPageCenterX, finalPageCenterZ, finalPageRadius, finalSectionOperation,
                    sectionOperationIds, operationEdges, finalSectionEnabled, finalSectionLabel));
        });
    }

    private static int bounded(int value, int min, int max, String label) {
        if (value < min || value > max) throw new IllegalArgumentException("Invalid " + label);
        return value;
    }

    private static void handle(ServerPlayerEntity player, int action, String oldRouteId, boolean enabled,
                               String transponderId, List<String> routeSectionIds,
                               String protectedSectionId, String nextSectionId, List<BlockPos> markerPositions,
                               List<String> conflicts, long graphRevision,
                               double pageCenterX, double pageCenterZ, double pageRadius,
                               int sectionOperation, List<String> sectionOperationIds, List<String> operationEdges,
                               boolean sectionEnabled, String sectionLabel) {
        if (!player.hasPermissionLevel(2)) {
            sendSnapshot(player, "Operator permission is required.");
            return;
        }
        String dimension = player.getServerWorld().getRegistryKey().getValue().toString();
        try {
            if (action == 0) {
                sendSnapshot(player, "Loaded current dimension.");
                return;
            }
            if (action == 6) {
                sendSnapshot(player, "Loaded rail graph page.", pageCenterX, pageCenterZ, pageRadius);
                return;
            }
            if (action == 9) {
                sendSnapshot(player, "Loaded full-network rail graph overview.",
                        player.getX(), player.getZ(), 4096, true);
                return;
            }
            if (action == 1) {
                saveRoute(player, dimension, oldRouteId, transponderId, routeSectionIds,
                        protectedSectionId, nextSectionId, conflicts);
                sendSnapshot(player, "Route saved.");
                return;
            }
            if (action == 5) {
                saveGraphSection(dimension, graphRevision, conflicts);
                sendSnapshot(player, "Rail graph section saved; virtual entry anchors prepared.");
                return;
            }
            if (action == 8) {
                RailGraphSnapshot graph = currentGraph(dimension, graphRevision);
                String replaceId = oldRouteId.isBlank() ? null : oldRouteId;
                RailGraphSectionPlan preview = plan(graph, conflicts);
                RailGraphSectionStore.validatePlan(preview, replaceId);
                List<RailGraphSectionPlan> previewPlans = new ArrayList<>();
                previewPlans.add(preview);
                if (sectionEnabled && replaceId != null) {
                    RailGraphSectionStore.Section source = RailGraphSectionStore.list(dimension).stream()
                            .filter(section -> section.sectionId.equals(replaceId)).findFirst()
                            .orElseThrow(() -> new IOException("Source section no longer exists."));
                    Set<String> selected = new java.util.HashSet<>(conflicts);
                    if (selected.size() != conflicts.size() || !source.edges.containsAll(selected)
                            || selected.isEmpty() || selected.size() == source.edges.size())
                        throw new IOException("Split preview must select a proper subset of the source section.");
                    List<String> remainder = source.edges.stream().filter(value -> !selected.contains(value)).toList();
                    RailGraphSectionPlan remainderPlan = plan(graph, remainder);
                    RailGraphSectionStore.validatePlan(remainderPlan, replaceId);
                    previewPlans.add(remainderPlan);
                }
                sendSnapshot(player, "Preview: " + preview.edges().size() + " selected rails, "
                        + preview.entryAnchors().size() + " directional virtual entries. "
                        + String.join("; ", preview.warnings()),
                        pageCenterX, pageCenterZ, pageRadius, false, previewPlans);
                return;
            }
            if (action == 7) {
                manageGraphSections(player, dimension, sectionOperation, sectionOperationIds,
                        graphRevision, operationEdges, sectionEnabled, sectionLabel);
                sendSnapshot(player, "Graph section operation completed.");
                return;
            }
            if (action == 4) {
                groupSectionMarkers(player, dimension, markerPositions);
                sendSnapshot(player, "Section markers grouped with a generated section ID.");
                return;
            }
            if (action == 3) {
                setRouteEnabled(player, dimension, oldRouteId, enabled);
                sendSnapshot(player, enabled ? "Route enabled." : "Route disabled.");
                return;
            }
            if (action == 2) {
                RouteConfigStore.RouteConfig existing = findRoute(dimension, oldRouteId);
                if (existing == null) throw new IOException("Selected route no longer exists.");
                if (VehicleSnapshotBridge.isRouteActive(dimension, oldRouteId))
                    throw new IOException("This route currently holds a reservation. Wait until it is released before deleting it.");
                if (!RouteConfigStore.delete(dimension, oldRouteId)) throw new IOException("Route was not deleted.");
                VehicleSnapshotBridge.removeRoute(dimension, oldRouteId);
                dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime
                        .setCustomRouteOverride(dimension, existing.transponderId, false);
                sendSnapshot(player, "Route deleted.");
                return;
            }
            throw new IOException("Unknown configuration action.");
        } catch (Exception exception) {
            Mtr4AtcFabric.LOGGER.warn("ATC GUI configuration rejected for {}: {}", player.getName().getString(), exception.getMessage());
            sendSnapshot(player, "Rejected: " + safeMessage(exception));
        }
    }

    private static void saveRoute(ServerPlayerEntity player, String dimension, String oldRouteId,
                                  String transponderId, List<String> sectionIds,
                                  String protectedSection, String nextSection, List<String> conflicts) throws IOException {
        if (transponderId == null || transponderId.isBlank() || protectedSection == null
                || protectedSection.isBlank() || sectionIds.isEmpty())
            throw new IOException("Select a transponder, protected section and at least one route section.");

        boolean physicalTransponder = TransponderRegistry.volumes(dimension).stream()
                .anyMatch(value -> value.transponderId().equals(transponderId));
        boolean virtualTransponder = dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime
                .virtualTransponderPositions(dimension).containsKey(transponderId);
        if (!physicalTransponder && !virtualTransponder)
            throw new IOException("The selected transponder is no longer loaded or its graph boundary is unavailable.");

        java.util.Set<String> availableIds = new java.util.HashSet<>();
        TrackSectionRegistry.volumes(dimension).forEach(section -> availableIds.add(section.sectionId().value()));
        java.util.Set<String> graphAvailableIds =
                dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime.availableSectionIds(dimension);
        availableIds.addAll(graphAvailableIds);
        List<String> sections = new ArrayList<>();
        for (String id : sectionIds) {
            if (id == null || id.isBlank() || !availableIds.contains(id))
                throw new IOException("A selected section is no longer available in the current dimension.");
            if (graphAvailableIds.contains(id) && VehicleSnapshotBridge.isGraphSectionBusy(dimension, id))
                throw new IOException("A selected graph section is occupied, reserved, or awaiting fresh vehicle telemetry.");
            if (!sections.contains(id)) sections.add(id);
        }
        if (!sections.contains(protectedSection))
            throw new IOException("The protected section must be included in the selected route.");
        if (nextSection != null && (!availableIds.contains(nextSection) || sections.contains(nextSection)))
            throw new IOException("The look-ahead section must be available and outside the route.");
        if (nextSection != null && graphAvailableIds.contains(nextSection)
                && VehicleSnapshotBridge.isGraphSectionBusy(dimension, nextSection))
            throw new IOException("The look-ahead graph section is occupied, reserved, or awaiting fresh vehicle telemetry.");

        List<RouteConfigStore.RouteConfig> current = RouteConfigStore.load();
        RouteConfigStore.RouteConfig old = oldRouteId.isBlank() ? null : findRoute(dimension, oldRouteId);
        if (!oldRouteId.isBlank() && old == null) throw new IOException("Selected route no longer exists.");
        if (old != null && old.isEnabled() && VehicleSnapshotBridge.isRouteActive(dimension, oldRouteId))
            throw new IOException("This route currently holds a reservation. Wait until it is released before editing it.");
        for (String conflict : conflicts) {
            if (conflict.equals(oldRouteId)) throw new IOException("A route cannot conflict with itself.");
            if (current.stream().noneMatch(route -> route.dimension.equals(dimension) && route.routeId.equals(conflict)))
                throw new IOException("A selected conflicting route no longer exists.");
        }
        for (RouteConfigStore.RouteConfig route : current) {
            if (route.dimension.equals(dimension) && !route.routeId.equals(oldRouteId)
                    && route.transponderId.equals(transponderId))
                throw new IOException("This transponder is already assigned to another route.");
        }
        if (old != null) {
            if (!availableIds.containsAll(old.sections) || !availableIds.contains(old.protectedSection)
                    || old.nextSection != null && !availableIds.contains(old.nextSection))
                throw new IOException("Every section used by the existing route must be available before editing it.");
        }

        String routeId = old == null ? "route-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20) : old.routeId;
        RouteConfigStore.RouteConfig config = new RouteConfigStore.RouteConfig(dimension, transponderId,
                routeId, protectedSection, nextSection, sections, List.copyOf(conflicts), 0, 1, 2);
        config.enabled = old == null ? Boolean.TRUE : old.isEnabled();
        RouteConfigStore.upsert(config, old == null ? null : old.routeId);
        dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime
                .setCustomRouteOverride(dimension, transponderId, true);
        try {
            if (old != null && old.isEnabled()) VehicleSnapshotBridge.removeRoute(dimension, old.routeId);
            if (config.isEnabled()) VehicleSnapshotBridge.configureRoute(dimension, transponderId, routeId,
                    sections.stream().map(dev.nestaida.mtr4atc.common.BlockSectionId::new)
                            .collect(java.util.stream.Collectors.toSet()),
                    java.util.Set.copyOf(conflicts),
                    new dev.nestaida.mtr4atc.common.BlockSectionId(protectedSection),
                    nextSection == null ? null : new dev.nestaida.mtr4atc.common.BlockSectionId(nextSection),
                    new dev.nestaida.mtr4atc.common.SignalOutputTable(java.util.Map.of(
                            dev.nestaida.mtr4atc.common.SignalAspect.STOP, new dev.nestaida.mtr4atc.common.SignalValue(0),
                            dev.nestaida.mtr4atc.common.SignalAspect.CAUTION, new dev.nestaida.mtr4atc.common.SignalValue(1),
                            dev.nestaida.mtr4atc.common.SignalAspect.PROCEED, new dev.nestaida.mtr4atc.common.SignalValue(2))));
        } catch (RuntimeException exception) {
            if (old != null) {
                try {
                    RouteConfigStore.upsert(old, routeId);
                    if (old.isEnabled()) configureFromConfig(player, old);
                } catch (Exception rollback) { exception.addSuppressed(rollback); }
            } else {
                try { RouteConfigStore.delete(dimension, routeId); } catch (IOException rollback) { exception.addSuppressed(rollback); }
                try { VehicleSnapshotBridge.removeRoute(dimension, routeId); } catch (RuntimeException rollback) { exception.addSuppressed(rollback); }
            }
            if (old == null || !old.transponderId.equals(transponderId)) {
                dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime
                        .setCustomRouteOverride(dimension, transponderId, false);
            }
            throw new IOException("The route could not be activated; the previous configuration was restored where possible.", exception);
        }
        if (old != null && !old.transponderId.equals(transponderId)) {
            dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime
                    .setCustomRouteOverride(dimension, old.transponderId, false);
        }
    }

    private static void manageGraphSections(ServerPlayerEntity player, String dimension, int operation,
            List<String> ids, long graphRevision, List<String> edgeValues,
            boolean enabled, String label) throws IOException {
        List<RailGraphSectionStore.Section> sections = RailGraphSectionStore.list(dimension);
        if (operation == 5) {
            if (ids.size() < 2) throw new IOException("Select at least two sections to merge.");
            Set<String> unique = new java.util.LinkedHashSet<>(ids);
            if (unique.size() != ids.size()) throw new IOException("A section was selected more than once.");
            List<String> allEdges = new ArrayList<>();
            boolean mergedEnabled = true;
            for (String id : unique) {
                requireSectionMutable(dimension, id, sections, true);
                RailGraphSectionStore.Section section = sections.stream()
                        .filter(value -> value.sectionId.equals(id)).findFirst().orElseThrow();
                allEdges.addAll(section.edges);
                mergedEnabled &= section.enabled;
            }
            RailGraphSnapshot graph = currentGraph(dimension, graphRevision);
            List<RailEdgeId> parsed = parseEdges(allEdges);
            RailGraphSectionPlan merged;
            try { merged = RailGraphSectionPlanner.plan(graph, parsed); }
            catch (IllegalArgumentException exception) { throw new IOException("Merged sections must form one connected rail component: " + exception.getMessage(), exception); }
            RailGraphSectionStore.replaceSections(dimension, unique, List.of(merged), mergedEnabled);
            dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime.invalidate(dimension);
            return;
        }

        if (ids.size() != 1) throw new IOException("This operation requires exactly one section.");
        String id = ids.get(0);
        RailGraphSectionStore.Section source = sections.stream()
                .filter(value -> value.sectionId.equals(id)).findFirst()
                .orElseThrow(() -> new IOException("Selected graph section no longer exists."));
        switch (operation) {
            case 0 -> {
                RailGraphSnapshot graph = currentGraph(dimension, graphRevision);
                if (VehicleSnapshotBridge.isGraphSectionBusy(dimension, id))
                    throw new IOException("Section is occupied, reserved, or waiting for fresh vehicle telemetry.");
                if (!enabled) requireSectionMutable(dimension, id, sections, true);
                // Rebuild boundary anchors from the current topology before activating a saved section.
                // This rejects missing edges and refreshes directional virtual triggers after graph changes.
                RailGraphSectionPlan refreshed = plan(graph, source.edges);
                RailGraphSectionStore.save(refreshed, id);
                RailGraphSectionStore.setEnabled(dimension, id, enabled);
            }
            case 1 -> {
                requireSectionMutable(dimension, id, sections, true);
                RailGraphSectionStore.delete(dimension, id);
            }
            case 2 -> RailGraphSectionStore.duplicate(dimension, id);
            case 3 -> {
                requireSectionMutable(dimension, id, sections, true);
                RailGraphSnapshot graph = currentGraph(dimension, graphRevision);
                RailGraphSectionPlan plan = plan(graph, edgeValues);
                RailGraphSectionStore.save(plan, id);
            }
            case 4 -> {
                requireSectionMutable(dimension, id, sections, true);
                RailGraphSnapshot graph = currentGraph(dimension, graphRevision);
                Set<String> selected = new java.util.LinkedHashSet<>(edgeValues);
                if (selected.size() != edgeValues.size() || !source.edges.containsAll(selected)
                        || selected.isEmpty() || selected.size() == source.edges.size())
                    throw new IOException("Select a non-empty proper subset of the source section rails.");
                List<String> remainder = source.edges.stream().filter(value -> !selected.contains(value)).toList();
                RailGraphSectionPlan first = plan(graph, new ArrayList<>(selected));
                RailGraphSectionPlan second = plan(graph, remainder);
                RailGraphSectionStore.replaceSections(dimension, Set.of(id), List.of(first, second), source.enabled);
            }
            case 6 -> RailGraphSectionStore.rename(dimension, id, label);
            default -> throw new IOException("Unknown graph section operation.");
        }
        dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime.invalidate(dimension);
    }

    private static RailGraphSnapshot currentGraph(String dimension, long revision) throws IOException {
        RailGraphSnapshot graph = TscRailGraphBridge.snapshot(dimension)
                .orElseThrow(() -> new IOException(TscRailGraphBridge.status(dimension)));
        if (graph.revision() != revision) throw new IOException("Rail graph changed; refresh the map and retry.");
        return graph;
    }

    private static List<RailEdgeId> parseEdges(List<String> values) throws IOException {
        List<RailEdgeId> result = new ArrayList<>();
        try { for (String value : values) result.add(RailEdgeId.parse(value)); }
        catch (IllegalArgumentException exception) { throw new IOException("Invalid rail edge identity.", exception); }
        return result;
    }

    private static RailGraphSectionPlan plan(RailGraphSnapshot graph, List<String> values) throws IOException {
        try { return RailGraphSectionPlanner.plan(graph, parseEdges(values)); }
        catch (IllegalArgumentException exception) { throw new IOException(exception.getMessage(), exception); }
    }

    private static void requireSectionMutable(String dimension, String id,
            List<RailGraphSectionStore.Section> sections, boolean requireNoRouteReferences) throws IOException {
        if (VehicleSnapshotBridge.isGraphSectionBusy(dimension, id))
            throw new IOException("Section is occupied or reserved; wait until its full train footprint has cleared.");
        if (requireNoRouteReferences) {
            for (RouteConfigStore.RouteConfig route : RouteConfigStore.load()) {
                if (!route.dimension.equals(dimension)) continue;
                if (route.sections.contains(id) || route.protectedSection.equals(id)
                        || id.equals(route.nextSection))
                    throw new IOException("A saved route references this section. Edit or remove that route first.");
            }
        }
    }

    private static void saveGraphSection(String dimension, long requestedRevision, List<String> selectedEdgeIds) throws IOException {
        RailGraphSnapshot graph = TscRailGraphBridge.snapshot(dimension)
                .orElseThrow(() -> new IOException(TscRailGraphBridge.status(dimension)));
        if (graph.revision() != requestedRevision) throw new IOException("Rail graph changed; refresh and select rails again.");
        List<RailEdgeId> selected = new ArrayList<>();
        try {
            for (String value : selectedEdgeIds) selected.add(RailEdgeId.parse(value));
        } catch (IllegalArgumentException exception) {
            throw new IOException("Invalid rail edge selection.", exception);
        }
        RailGraphSectionPlan plan;
        try { plan = RailGraphSectionPlanner.plan(graph, selected); }
        catch (IllegalArgumentException exception) { throw new IOException(exception.getMessage(), exception); }
        RailGraphSectionStore.save(plan);
        dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime.invalidate(dimension);
    }

    private static void groupSectionMarkers(ServerPlayerEntity player, String dimension, List<BlockPos> positions) throws IOException {
        if (positions.size() < 2 || positions.size() > MAX_SELECTIONS)
            throw new IOException("Select at least two section markers.");
        java.util.Set<BlockPos> uniquePositions = new java.util.HashSet<>(positions);
        if (uniquePositions.size() != positions.size()) throw new IOException("A section marker was selected more than once.");
        long chunkKey = new net.minecraft.util.math.ChunkPos(positions.get(0)).toLong();
        if (positions.stream().anyMatch(pos -> new net.minecraft.util.math.ChunkPos(pos).toLong() != chunkKey))
            throw new IOException("For fail-safe chunk availability, grouped section markers must be in the same chunk.");
        List<TrackSectionBlockEntity> markers = new ArrayList<>();
        java.util.Set<String> oldIds = new java.util.HashSet<>();
        for (BlockPos pos : positions) {
            TrackSectionBlockEntity marker = loadedSection(player, pos);
            markers.add(marker);
            oldIds.add(marker.getSectionId());
        }
        if (oldIds.size() != markers.size()
                || oldIds.stream().anyMatch(id -> !id.matches("sec-[0-9a-f]{16}")))
            throw new IOException("Only individual auto-generated section markers can be grouped. Existing groups and legacy IDs cannot be partially regrouped.");
        for (RouteConfigStore.RouteConfig route : RouteConfigStore.load()) {
            if (!route.dimension.equals(dimension)) continue;
            boolean referenced = route.sections.stream().anyMatch(oldIds::contains)
                    || oldIds.contains(route.protectedSection)
                    || route.nextSection != null && oldIds.contains(route.nextSection);
            if (referenced) throw new IOException("Edit or remove routes using these sections before grouping their markers.");
        }
        String generatedId = "sec-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        for (TrackSectionBlockEntity marker : markers) marker.configure(generatedId);
    }

    private static void setRouteEnabled(ServerPlayerEntity player, String dimension, String routeId, boolean enabled) throws IOException {
        RouteConfigStore.RouteConfig old = findRoute(dimension, routeId);
        if (old == null) {
            if (VehicleSnapshotBridge.isRouteActive(dimension, routeId))
                throw new IOException("This route currently holds a reservation. Wait until it is released before changing its state.");
            var generatedTarget = dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime.generatedRoutes(dimension)
                    .stream().filter(route -> route.id().equals(routeId)).findFirst().orElse(null);
            if (enabled && generatedTarget != null
                    && dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime.generatedRoutes(dimension).stream()
                    .filter(route -> route.entryNode().equals(generatedTarget.entryNode())
                            && route.approachEdge().equals(generatedTarget.approachEdge()))
                    .anyMatch(route -> VehicleSnapshotBridge.isRouteActive(dimension, route.id())))
                throw new IOException("Another alternative from this physical entry currently holds a reservation.");
            if (!dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime
                    .setGeneratedRouteEnabled(dimension, routeId, enabled))
                throw new IOException("Selected generated route no longer exists; refresh the map.");
            if (!enabled) {
                VehicleSnapshotBridge.removeRoute(dimension, routeId);
            } else if (generatedTarget != null) {
                dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime.generatedRoutes(dimension).stream()
                        .filter(route -> route.entryNode().equals(generatedTarget.entryNode())
                                && route.approachEdge().equals(generatedTarget.approachEdge())
                                && !route.id().equals(routeId))
                        .forEach(route -> VehicleSnapshotBridge.removeRoute(dimension, route.id()));
            }
            return;
        }
        if (old.isEnabled() == enabled) return;
        if (VehicleSnapshotBridge.isRouteActive(dimension, routeId))
            throw new IOException("This route currently holds a reservation. Wait until it is released before changing its state.");
        RouteConfigStore.RouteConfig changed = new RouteConfigStore.RouteConfig(old.dimension, old.transponderId,
                old.routeId, old.protectedSection, old.nextSection, old.sections, old.conflicts,
                old.stop, old.caution, old.proceed);
        changed.enabled = enabled;
        if (!enabled) {
            VehicleSnapshotBridge.removeRoute(dimension, routeId);
            dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime
                    .setCustomRouteOverride(dimension, old.transponderId, true);
            try {
                RouteConfigStore.upsert(changed, routeId);
            } catch (IOException exception) {
                configureFromConfig(player, old);
                throw exception;
            }
        } else {
            RouteConfigStore.upsert(changed, routeId);
            try {
                configureFromConfig(player, changed);
            } catch (Exception exception) {
                try { RouteConfigStore.upsert(old, routeId); } catch (IOException rollback) { exception.addSuppressed(rollback); }
                throw new IOException("Route could not be enabled because its markers are unavailable or invalid.", exception);
            }
        }
    }

    private static void configureFromConfig(ServerPlayerEntity player, RouteConfigStore.RouteConfig config) throws IOException {
        String dimension = player.getServerWorld().getRegistryKey().getValue().toString();
        boolean physicalTransponder = TransponderRegistry.volumes(dimension).stream()
                .anyMatch(value -> value.transponderId().equals(config.transponderId));
        boolean virtualTransponder = dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime
                .virtualTransponderPositions(dimension).containsKey(config.transponderId);
        if (!physicalTransponder && !virtualTransponder)
            throw new IOException("The route transponder is not currently available.");
        java.util.Set<String> availableIds = new java.util.HashSet<>();
        TrackSectionRegistry.volumes(dimension).forEach(section -> availableIds.add(section.sectionId().value()));
        java.util.Set<String> graphAvailableIds =
                dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime.availableSectionIds(dimension);
        availableIds.addAll(graphAvailableIds);
        if (!availableIds.containsAll(config.sections))
            throw new IOException("Load or restore every graph section and marker used by this route before enabling it.");
        if (!availableIds.contains(config.protectedSection)
                || config.nextSection != null && !availableIds.contains(config.nextSection))
            throw new IOException("The protected and look-ahead sections must be available before enabling this route.");
        for (String id : config.sections) {
            if (graphAvailableIds.contains(id) && VehicleSnapshotBridge.isGraphSectionBusy(dimension, id))
                throw new IOException("A graph section is occupied, reserved, or awaiting fresh vehicle telemetry.");
        }
        if (config.nextSection != null && graphAvailableIds.contains(config.nextSection)
                && VehicleSnapshotBridge.isGraphSectionBusy(dimension, config.nextSection))
            throw new IOException("The look-ahead graph section is occupied or awaiting fresh vehicle telemetry.");
        VehicleSnapshotBridge.configureRoute(dimension, config.transponderId, config.routeId,
                config.sections.stream().map(dev.nestaida.mtr4atc.common.BlockSectionId::new)
                        .collect(java.util.stream.Collectors.toSet()),
                java.util.Set.copyOf(config.conflicts),
                new dev.nestaida.mtr4atc.common.BlockSectionId(config.protectedSection),
                config.nextSection == null ? null : new dev.nestaida.mtr4atc.common.BlockSectionId(config.nextSection),
                new dev.nestaida.mtr4atc.common.SignalOutputTable(java.util.Map.of(
                        dev.nestaida.mtr4atc.common.SignalAspect.STOP, new dev.nestaida.mtr4atc.common.SignalValue(config.stop),
                        dev.nestaida.mtr4atc.common.SignalAspect.CAUTION, new dev.nestaida.mtr4atc.common.SignalValue(config.caution),
                        dev.nestaida.mtr4atc.common.SignalAspect.PROCEED, new dev.nestaida.mtr4atc.common.SignalValue(config.proceed))));
    }

    private static TrackSectionBlockEntity loadedSection(ServerPlayerEntity player, BlockPos pos) throws IOException {
        if (!player.getServerWorld().isChunkLoaded(pos)) throw new IOException("A selected track-section marker is no longer loaded.");
        if (!(player.getServerWorld().getBlockEntity(pos) instanceof TrackSectionBlockEntity marker))
            throw new IOException("A selected track-section marker no longer exists.");
        return marker;
    }

    private static TransponderBlockEntity loadedTransponder(ServerPlayerEntity player, BlockPos pos) throws IOException {
        if (!player.getServerWorld().isChunkLoaded(pos)) throw new IOException("A selected transponder is no longer loaded.");
        if (!(player.getServerWorld().getBlockEntity(pos) instanceof TransponderBlockEntity marker))
            throw new IOException("A selected transponder no longer exists.");
        return marker;
    }

    private static RouteConfigStore.RouteConfig findRoute(String dimension, String routeId) throws IOException {
        return RouteConfigStore.load().stream().filter(route -> route.dimension.equals(dimension)
                && route.routeId.equals(routeId)).findFirst().orElse(null);
    }

    private static void sendSnapshot(ServerPlayerEntity player, String status) {
        sendSnapshot(player, status, player.getX(), player.getZ(), 4096);
    }

    private static void sendSnapshot(ServerPlayerEntity player, String status,
                                     double pageCenterX, double pageCenterZ, double pageRadius) {
        sendSnapshot(player, status, pageCenterX, pageCenterZ, pageRadius, false);
    }

    private static void sendSnapshot(ServerPlayerEntity player, String status,
                                     double pageCenterX, double pageCenterZ, double pageRadius, boolean overview) {
        sendSnapshot(player, status, pageCenterX, pageCenterZ, pageRadius, overview, null);
    }

    private static void sendSnapshot(ServerPlayerEntity player, String status,
                                     double pageCenterX, double pageCenterZ, double pageRadius,
                                     boolean overview, List<RailGraphSectionPlan> previewPlans) {
        String dimension = player.getServerWorld().getRegistryKey().getValue().toString();
        if (VehicleSnapshotBridge.isTelemetryDegraded(dimension))
            status += " | FAIL-CLOSED: vehicle telemetry was lost or became stale; restart required after resolving the cause.";
        Map<String, BlockPos> sectionPositions = new java.util.LinkedHashMap<>();
        Map<String, Vec3> graphSectionPositions =
                dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime.graphSectionPositions(dimension);
        graphSectionPositions.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            Vec3 point = entry.getValue();
            sectionPositions.putIfAbsent(entry.getKey(),
                    new BlockPos((int) Math.floor(point.x()), (int) Math.floor(point.y()), (int) Math.floor(point.z())));
        });
        Map<String, TransponderEntry> transponderEntries = new java.util.LinkedHashMap<>();
        Map<String, Vec3> virtualDirections =
                dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime.virtualTransponderDirections(dimension);
        dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime.virtualTransponderPositions(dimension)
                .entrySet().stream().sorted(Map.Entry.comparingByKey()).limit(4096).forEach(entry -> {
                    Vec3 point = entry.getValue();
                    transponderEntries.putIfAbsent(entry.getKey(), new TransponderEntry(entry.getKey(),
                            new BlockPos((int) Math.floor(point.x()), (int) Math.floor(point.y()), (int) Math.floor(point.z())),
                            0, true, true, false, virtualDirections.getOrDefault(entry.getKey(), new Vec3(0, 0, 0))));
                });
        Map<String, Vec3> generatedDirections =
                dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime.generatedTransponderDirections(dimension);
        dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime.generatedTransponderPositions(dimension)
                .entrySet().stream().sorted(Map.Entry.comparingByKey()).limit(4096).forEach(entry -> {
                    Vec3 point = entry.getValue();
                    transponderEntries.putIfAbsent(entry.getKey(), new TransponderEntry(entry.getKey(),
                            new BlockPos((int) Math.floor(point.x()), (int) Math.floor(point.y()), (int) Math.floor(point.z())),
                            0, true, true, false, generatedDirections.getOrDefault(entry.getKey(), new Vec3(0, 0, 0))));
                });
        if (previewPlans != null && !previewPlans.isEmpty()) {
            RailGraphSnapshot current = TscRailGraphBridge.snapshot(dimension).orElse(null);
            for (RailGraphSectionPlan previewPlan : previewPlans) {
                dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime.previewEntries(current, previewPlan)
                        .forEach(entry -> transponderEntries.put(entry.id(), new TransponderEntry(entry.id(),
                                new BlockPos((int) Math.floor(entry.position().x()),
                                        (int) Math.floor(entry.position().y()), (int) Math.floor(entry.position().z())),
                                0, true, true, true, entry.direction())));
            }
        }
        List<RouteConfigStore.RouteConfig> routes;
        try {
            routes = RouteConfigStore.load().stream().filter(route -> route.dimension.equals(dimension)).limit(256).toList();
        } catch (IOException exception) {
            routes = List.of();
            status = "Could not read routes.json: " + safeMessage(exception);
        }
        PacketByteBuf out = PacketByteBufs.create();
        out.writeString(status, 512);
        List<Map.Entry<String, BlockPos>> sentSections = sectionPositions.entrySet().stream().limit(4096).toList();
        List<TransponderEntry> sentTransponders = transponderEntries.values().stream()
                .sorted(java.util.Comparator.comparing((TransponderEntry entry) -> !entry.preview())
                        .thenComparing(TransponderEntry::id))
                .limit(4096).toList();
        java.util.Set<String> sentSectionIds = sentSections.stream().map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet());
        java.util.Set<String> sentTransponderIds = sentTransponders.stream().map(TransponderEntry::id).collect(java.util.stream.Collectors.toSet());
        out.writeVarInt(sentSections.size());
        for (Map.Entry<String, BlockPos> section : sentSections) {
            out.writeString(section.getKey(), 128);
            out.writeBlockPos(section.getValue());
            out.writeBoolean(graphSectionPositions.containsKey(section.getKey()));
        }
        out.writeVarInt(sentTransponders.size());
        for (TransponderEntry transponder : sentTransponders) {
            out.writeString(transponder.id(), 128);
            out.writeBlockPos(transponder.pos());
            out.writeInt(transponder.fallback());
            out.writeBoolean(transponder.virtual());
            out.writeBoolean(transponder.directional());
            out.writeBoolean(transponder.preview());
            out.writeDouble(transponder.directionX());
            out.writeDouble(transponder.directionY());
            out.writeDouble(transponder.directionZ());
        }
        List<dev.nestaida.mtr4atc.common.GeneratedRoutePlanner.GeneratedRoute> generatedRoutes =
                dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime.generatedRoutes(dimension);
        out.writeVarInt(Math.min(256, routes.size() + generatedRoutes.size()));
        int writtenRoutes = 0;
        for (RouteConfigStore.RouteConfig route : routes) {
            if (writtenRoutes++ >= 256) break;
            out.writeString(route.routeId, 128);
            out.writeBoolean(route.isEnabled());
            boolean ready = route.isEnabled() && VehicleSnapshotBridge.isRouteConfigured(dimension, route.routeId)
                    && sentTransponderIds.contains(route.transponderId)
                    && sentSectionIds.containsAll(route.sections) && sentSectionIds.contains(route.protectedSection)
                    && (route.nextSection == null || sentSectionIds.contains(route.nextSection));
            out.writeBoolean(ready);
            out.writeString(route.transponderId, 128);
            out.writeString(route.protectedSection, 128);
            out.writeBoolean(route.nextSection != null);
            if (route.nextSection != null) out.writeString(route.nextSection, 128);
            out.writeVarInt(route.sections.size());
            route.sections.forEach(id -> out.writeString(id, 128));
            out.writeVarInt(route.conflicts.size());
            route.conflicts.forEach(id -> out.writeString(id, 128));
            out.writeVarInt(0);
        }
        for (var route : generatedRoutes) {
            if (writtenRoutes++ >= 256) break;
            String protectedId = route.sectionIds().get(0);
            boolean routeEnabled = !dev.nestaida.mtr4atc.fabric.tsc.RailGraphSectionRuntime
                    .isGeneratedRouteDisabled(dimension, route.id());
            out.writeString(route.id(), 128);
            out.writeBoolean(routeEnabled);
            boolean ready = routeEnabled && VehicleSnapshotBridge.isRouteConfigured(dimension, route.id())
                    && sentTransponderIds.contains(route.transponderId())
                    && sentSectionIds.containsAll(route.sectionIds()) && sentSectionIds.contains(protectedId)
                    && (route.lookAheadSection() == null || sentSectionIds.contains(route.lookAheadSection()));
            out.writeBoolean(ready);
            out.writeString(route.transponderId(), 128);
            out.writeString(protectedId, 128);
            out.writeBoolean(route.lookAheadSection() != null);
            if (route.lookAheadSection() != null) out.writeString(route.lookAheadSection(), 128);
            out.writeVarInt(route.sectionIds().size());
            route.sectionIds().forEach(id -> out.writeString(id, 128));
            List<String> generatedConflicts = route.conflictingRouteIds().stream().sorted().limit(128).toList();
            out.writeVarInt(generatedConflicts.size());
            generatedConflicts.forEach(id -> out.writeString(id, 128));
            List<DirectionArrowData> arrows = new ArrayList<>();
            for (int index = 0; index < route.sectionIds().size(); index++) {
                RailNodeId startNode = index == 0 ? route.entryNode()
                        : route.transitions().get(index - 1).node();
                RailNodeId endNode = index < route.transitions().size()
                        ? route.transitions().get(index).node() : route.exitNode();
                if (startNode != null && endNode != null && !startNode.equals(endNode))
                    arrows.add(new DirectionArrowData(route.sectionIds().get(index),
                            startNode.x() + 0.5, startNode.z() + 0.5,
                            endNode.x() + 0.5, endNode.z() + 0.5));
            }
            out.writeVarInt(arrows.size());
            for (DirectionArrowData arrow : arrows) {
                out.writeString(arrow.sectionId(), 128);
                out.writeDouble(arrow.startX());
                out.writeDouble(arrow.startZ());
                out.writeDouble(arrow.endX());
                out.writeDouble(arrow.endZ());
            }
        }
        java.util.Map<String, String> sectionOwnerByEdge = new java.util.HashMap<>();
        List<RailGraphSectionStore.Section> graphSections;
        try {
            graphSections = RailGraphSectionStore.list(dimension);
            for (RailGraphSectionStore.Section section : graphSections) {
                if (section.enabled) for (String edge : section.edges) sectionOwnerByEdge.putIfAbsent(edge, section.sectionId);
            }
        } catch (IOException exception) {
            graphSections = List.of();
            status = "Graph section store unavailable: " + safeMessage(exception);
        }
        java.util.Optional<RailGraphSnapshot> graphOptional = TscRailGraphBridge.snapshot(dimension);
        out.writeBoolean(graphOptional.isPresent());
        if (graphOptional.isPresent()) {
            RailGraphSnapshot graph = graphOptional.get();
            out.writeLong(graph.revision());
            List<RailGraphEdge> visibleEdges;
            boolean truncated;
            if (overview) {
                List<RailGraphEdge> allEdges = new ArrayList<>(graph.edges());
                int stride = Math.max(1, (int) Math.ceil((double) allEdges.size() / 4096));
                List<RailGraphEdge> sample = new ArrayList<>();
                for (int i = 0; i < allEdges.size() && sample.size() < 4096; i += stride) sample.add(allEdges.get(i));
                visibleEdges = List.copyOf(sample);
                truncated = allEdges.size() > 4096;
            } else {
                visibleEdges = graph.edges().stream()
                        .filter(edge -> horizontalDistanceSquared(edge, pageCenterX, pageCenterZ) <= pageRadius * pageRadius)
                        .sorted(java.util.Comparator.comparing(edge -> edge.id().value()))
                        .limit(4097).toList();
                truncated = visibleEdges.size() > 4096;
                if (truncated) visibleEdges = visibleEdges.subList(0, 4096);
            }
            out.writeBoolean(truncated);
            out.writeBoolean(overview);
            double minX = graph.nodes().stream().mapToLong(RailNodeId::x).min().orElse(0);
            double maxX = graph.nodes().stream().mapToLong(RailNodeId::x).max().orElse(0);
            double minZ = graph.nodes().stream().mapToLong(RailNodeId::z).min().orElse(0);
            double maxZ = graph.nodes().stream().mapToLong(RailNodeId::z).max().orElse(0);
            out.writeDouble(minX);
            out.writeDouble(maxX);
            out.writeDouble(minZ);
            out.writeDouble(maxZ);
            out.writeVarInt(visibleEdges.size());
            for (RailGraphEdge edge : visibleEdges) {
                out.writeString(edge.id().value(), 256);
                int sampleCount = Math.min(4, edge.geometry().size());
                out.writeVarInt(sampleCount);
                for (int i = 0; i < sampleCount; i++) {
                    int index = sampleCount == 1 ? 0 : (int) Math.round((double) i * (edge.geometry().size() - 1) / (sampleCount - 1));
                    Vec3 point = edge.geometry().get(index);
                    out.writeDouble(point.x());
                    out.writeDouble(point.z());
                }
                out.writeString(sectionOwnerByEdge.getOrDefault(edge.id().value(), ""), 128);
                out.writeDouble(edge.first().x() + 0.5);
                out.writeDouble(edge.first().z() + 0.5);
                out.writeVarInt(graph.nodeDegree(edge.first()));
                out.writeDouble(edge.second().x() + 0.5);
                out.writeDouble(edge.second().z() + 0.5);
                out.writeVarInt(graph.nodeDegree(edge.second()));
            }
        } else {
            out.writeString(TscRailGraphBridge.status(dimension), 512);
        }
        List<RailGraphSectionStore.Section> sentGraphSections = graphSections.stream().limit(512).toList();
        out.writeVarInt(sentGraphSections.size());
        for (RailGraphSectionStore.Section section : sentGraphSections) {
            out.writeString(section.sectionId, 128);
            out.writeString(section.label == null ? "閉塞" : section.label, 48);
            out.writeBoolean(section.enabled);
            out.writeVarInt(section.edges.size());
        }
        ServerPlayNetworking.send(player, RESPONSE, out);
    }

    private static double horizontalDistanceSquared(RailGraphEdge edge, double x, double z) {
        List<Vec3> points = edge.geometry();
        double best = Double.POSITIVE_INFINITY;
        for (int i = 1; i < points.size(); i++) {
            Vec3 a = points.get(i - 1), b = points.get(i);
            double dx = b.x() - a.x(), dz = b.z() - a.z();
            double length = dx * dx + dz * dz;
            double t = length < 1.0E-12 ? 0 : Math.max(0, Math.min(1,
                    ((x - a.x()) * dx + (z - a.z()) * dz) / length));
            double px = x - (a.x() + t * dx), pz = z - (a.z() + t * dz);
            best = Math.min(best, px * px + pz * pz);
        }
        return best;
    }

    private record DirectionArrowData(String sectionId, double startX, double startZ, double endX, double endZ) {}

    private record TransponderEntry(String id, BlockPos pos, int fallback, boolean virtual,
                                    boolean directional, boolean preview, Vec3 direction) {
        double directionX() { return direction.x(); }
        double directionY() { return direction.y(); }
        double directionZ() { return direction.z(); }
    }

    private static String safeMessage(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? exception.getClass().getSimpleName() : message;
    }
}
