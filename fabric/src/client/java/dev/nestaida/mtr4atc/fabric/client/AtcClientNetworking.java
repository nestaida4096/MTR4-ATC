package dev.nestaida.mtr4atc.fabric.client;

import dev.nestaida.mtr4atc.fabric.Mtr4AtcFabric;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.Identifier;
import net.minecraft.network.PacketByteBuf;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Client transport only; all authoritative validation and persistence run on the server. */
public final class AtcClientNetworking {
    private static final Identifier REQUEST = Mtr4AtcFabric.id("config_request");
    private static final Identifier RESPONSE = Mtr4AtcFabric.id("config_response");
    private static Consumer<Snapshot> listener = ignored -> {};
    private AtcClientNetworking() {}

    public static void listen(Consumer<Snapshot> callback) { listener = callback == null ? ignored -> {} : callback; }

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(RESPONSE, (client, handler, buf, responseSender) -> {
            Snapshot snapshot = readSnapshot(buf);
            client.execute(() -> listener.accept(snapshot));
        });
    }

    public static void manageGraphSections(int operation, List<String> sectionIds, boolean enabled,
                                            long revision, List<String> edgeIds, String label) {
        if (sectionIds == null || sectionIds.isEmpty() || sectionIds.size() > 128
                || edgeIds == null || edgeIds.size() > 8192) return;
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(7);
        buf.writeVarInt(operation);
        buf.writeVarInt(sectionIds.size());
        sectionIds.forEach(value -> buf.writeString(value, 128));
        if (operation == 0) {
            buf.writeBoolean(enabled);
            buf.writeLong(revision);
        }
        if (operation == 3 || operation == 4 || operation == 5) buf.writeLong(revision);
        if (operation == 3 || operation == 4) {
            buf.writeVarInt(edgeIds.size());
            edgeIds.forEach(value -> buf.writeString(value, 256));
        }
        if (operation == 6) buf.writeString(label == null ? "" : label, 48);
        ClientPlayNetworking.send(REQUEST, buf);
    }

    public static void previewGraphMerge(long revision, List<String> sectionIds,
                                         double centerX, double centerZ, double radius, boolean overview) {
        if (sectionIds == null || sectionIds.size() < 2 || sectionIds.size() > 128
                || !Double.isFinite(centerX) || !Double.isFinite(centerZ) || !Double.isFinite(radius)) return;
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(10);
        buf.writeLong(revision);
        buf.writeVarInt(sectionIds.size());
        sectionIds.forEach(value -> buf.writeString(value, 128));
        buf.writeDouble(centerX);
        buf.writeDouble(centerZ);
        buf.writeDouble(Math.max(64, Math.min(4096, radius)));
        buf.writeBoolean(overview);
        ClientPlayNetworking.send(REQUEST, buf);
    }

    public static void previewGraphSection(long revision, List<String> edgeIds,
                                           double centerX, double centerZ, double radius,
                                           String replaceSectionId, boolean splitMode) {
        if (edgeIds == null || edgeIds.isEmpty() || edgeIds.size() > 8192
                || !Double.isFinite(centerX) || !Double.isFinite(centerZ) || !Double.isFinite(radius)) return;
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(8);
        buf.writeLong(revision);
        buf.writeVarInt(edgeIds.size());
        edgeIds.forEach(value -> buf.writeString(value, 256));
        buf.writeDouble(centerX);
        buf.writeDouble(centerZ);
        buf.writeDouble(Math.max(64, Math.min(4096, radius)));
        buf.writeString(replaceSectionId == null ? "" : replaceSectionId, 128);
        buf.writeBoolean(splitMode);
        ClientPlayNetworking.send(REQUEST, buf);
    }

    public static void saveGraphSection(long revision, List<String> edgeIds) {
        if (edgeIds == null || edgeIds.isEmpty() || edgeIds.size() > 8192) return;
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(5);
        buf.writeLong(revision);
        buf.writeVarInt(edgeIds.size());
        edgeIds.forEach(value -> buf.writeString(value, 256));
        ClientPlayNetworking.send(REQUEST, buf);
    }

    public static void refreshGraphOverview() {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(9);
        ClientPlayNetworking.send(REQUEST, buf);
    }

    public static void refresh() {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(0);
        ClientPlayNetworking.send(REQUEST, buf);
    }

    public static void refreshGraphPage(double centerX, double centerZ, double radius) {
        if (!Double.isFinite(centerX) || !Double.isFinite(centerZ) || !Double.isFinite(radius)) return;
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(6);
        buf.writeDouble(centerX);
        buf.writeDouble(centerZ);
        buf.writeDouble(Math.max(64, Math.min(4096, radius)));
        ClientPlayNetworking.send(REQUEST, buf);
    }

    public static void save(String oldRouteId, String transponderId, List<String> sections,
                            String protectedSection, String nextSection, List<String> conflicts) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(1);
        buf.writeString(oldRouteId == null ? "" : oldRouteId, 128);
        buf.writeString(transponderId, 128);
        buf.writeVarInt(sections.size());
        sections.forEach(value -> buf.writeString(value, 128));
        buf.writeString(protectedSection, 128);
        buf.writeBoolean(nextSection != null);
        if (nextSection != null) buf.writeString(nextSection, 128);
        buf.writeVarInt(conflicts.size());
        conflicts.forEach(value -> buf.writeString(value, 128));
        ClientPlayNetworking.send(REQUEST, buf);
    }

    public static void delete(String routeId) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(2);
        buf.writeString(routeId, 128);
        ClientPlayNetworking.send(REQUEST, buf);
    }

    public static void groupSections(List<BlockPos> markers) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(4);
        buf.writeVarInt(markers.size());
        markers.forEach(buf::writeBlockPos);
        ClientPlayNetworking.send(REQUEST, buf);
    }

    public static void setEnabled(String routeId, boolean enabled) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(3);
        buf.writeString(routeId, 128);
        buf.writeBoolean(enabled);
        ClientPlayNetworking.send(REQUEST, buf);
    }

    private static Snapshot readSnapshot(PacketByteBuf buf) {
        String status = buf.readString(512);
        int sectionCount = bounded(buf.readVarInt(), 0, 4096);
        List<Marker> sections = new ArrayList<>();
        for (int i = 0; i < sectionCount; i++)
            sections.add(new Marker(buf.readString(128), buf.readBlockPos(), buf.readBoolean()));
        int transponderCount = bounded(buf.readVarInt(), 0, 4096);
        List<Transponder> transponders = new ArrayList<>();
        for (int i = 0; i < transponderCount; i++)
            transponders.add(new Transponder(buf.readString(128), buf.readBlockPos(), buf.readInt(),
                    buf.readBoolean(), buf.readBoolean(), buf.readBoolean(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble()));
        int routeCount = bounded(buf.readVarInt(), 0, 256);
        List<Route> routes = new ArrayList<>();
        for (int i = 0; i < routeCount; i++) {
            String id = buf.readString(128);
            boolean enabled = buf.readBoolean();
            boolean ready = buf.readBoolean();
            String transponder = buf.readString(128), protectedSection = buf.readString(128);
            String next = buf.readBoolean() ? buf.readString(128) : null;
            int count = bounded(buf.readVarInt(), 1, 128);
            List<String> routeSections = new ArrayList<>();
            for (int j = 0; j < count; j++) routeSections.add(buf.readString(128));
            int conflictCount = bounded(buf.readVarInt(), 0, 128);
            List<String> conflicts = new ArrayList<>();
            for (int j = 0; j < conflictCount; j++) conflicts.add(buf.readString(128));
            int arrowCount = bounded(buf.readVarInt(), 0, 128);
            List<DirectionArrow> arrows = new ArrayList<>();
            for (int j = 0; j < arrowCount; j++)
                arrows.add(new DirectionArrow(buf.readString(128), buf.readDouble(), buf.readDouble(),
                        buf.readDouble(), buf.readDouble()));
            routes.add(new Route(id, enabled, ready, transponder, protectedSection, next,
                    routeSections, conflicts, arrows));
        }
        boolean graphAvailable = buf.readBoolean();
        long graphRevision = -1;
        boolean graphTruncated = false;
        boolean graphOverview = false;
        double graphMinX = Double.NaN, graphMaxX = Double.NaN, graphMinZ = Double.NaN, graphMaxZ = Double.NaN;
        String graphStatus = "";
        List<GraphEdge> graphEdges = new ArrayList<>();
        if (graphAvailable) {
            graphRevision = buf.readLong();
            graphTruncated = buf.readBoolean();
            graphOverview = buf.readBoolean();
            graphMinX = buf.readDouble();
            graphMaxX = buf.readDouble();
            graphMinZ = buf.readDouble();
            graphMaxZ = buf.readDouble();
            int graphCount = bounded(buf.readVarInt(), 0, 4096);
            for (int i = 0; i < graphCount; i++) {
                String id = buf.readString(256);
                int pointCount = bounded(buf.readVarInt(), 2, 4);
                List<MapPoint> points = new ArrayList<>();
                for (int point = 0; point < pointCount; point++)
                    points.add(new MapPoint(buf.readDouble(), buf.readDouble()));
                String sectionId = buf.readString(128);
                double firstX = buf.readDouble(), firstZ = buf.readDouble();
                int firstDegree = bounded(buf.readVarInt(), 0, 64);
                double secondX = buf.readDouble(), secondZ = buf.readDouble();
                int secondDegree = bounded(buf.readVarInt(), 0, 64);
                graphEdges.add(new GraphEdge(id, List.copyOf(points), sectionId,
                        firstX, firstZ, firstDegree, secondX, secondZ, secondDegree));
            }
        } else {
            graphStatus = buf.readString(512);
        }
        int graphSectionCount = bounded(buf.readVarInt(), 0, 512);
        List<GraphSection> graphSections = new ArrayList<>();
        for (int i = 0; i < graphSectionCount; i++) {
            String id = buf.readString(128), label = buf.readString(48);
            boolean enabled = buf.readBoolean();
            int totalEdgeCount = bounded(buf.readVarInt(), 0, 8192);
            graphSections.add(new GraphSection(id, label, enabled, totalEdgeCount));
        }
        return new Snapshot(status, sections, transponders, routes, graphAvailable, graphRevision,
                graphTruncated, graphOverview, graphMinX, graphMaxX, graphMinZ, graphMaxZ,
                graphStatus, graphEdges, graphSections);
    }

    private static int bounded(int value, int min, int max) {
        if (value < min || value > max) throw new IllegalArgumentException("Invalid ATC GUI response size");
        return value;
    }

    public record Marker(String sectionId, BlockPos pos, boolean graph) {}
    public record Transponder(String id, BlockPos pos, int fallback, boolean virtual,
                              boolean directional, boolean preview,
                              double directionX, double directionY, double directionZ) {}
    public record Route(String id, boolean enabled, boolean ready, String transponderId, String protectedSection, String nextSection,
                        List<String> sections, List<String> conflicts, List<DirectionArrow> directionArrows) {}
    public record DirectionArrow(String sectionId, double startX, double startZ, double endX, double endZ) {}
    public record MapPoint(double x, double z) {}
    public record GraphEdge(String id, List<MapPoint> points, String sectionId,
                            double firstX, double firstZ, int firstDegree,
                            double secondX, double secondZ, int secondDegree) {}
    public record GraphSection(String id, String label, boolean enabled, int totalEdgeCount) {}
    public record Snapshot(String status, List<Marker> sections, List<Transponder> transponders, List<Route> routes,
                           boolean graphAvailable, long graphRevision, boolean graphTruncated,
                           boolean graphOverview, double graphMinX, double graphMaxX, double graphMinZ, double graphMaxZ,
                           String graphStatus, List<GraphEdge> graphEdges, List<GraphSection> graphSections) {
        public Snapshot(String status, List<Marker> sections, List<Transponder> transponders, List<Route> routes) {
            this(status, sections, transponders, routes, false, -1, false, false,
                    Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                    "Rail graph not requested", List.of(), List.of());
        }
    }
}
