package dev.nestaida.mtr4atc.fabric.tsc;

import dev.nestaida.mtr4atc.common.*;
import org.mtr.core.data.Rail;
import org.mtr.core.simulation.Simulator;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Copies TSC's already-loaded rail graph and RailMath centrelines. No Minecraft world,
 * block-state, chunk lookup, or chunk-loading API is used here.
 */
public final class TscRailGraphBridge {
    private static final int MAX_RAILS = 100_000;
    private static final int MAX_GEOMETRY_SAMPLES = 64;
    private static final long REFRESH_NANOS = 3_000_000_000L;
    private static final long MAX_GRAPH_STALE_NANOS = 10_000_000_000L;
    private static final Map<String, Published> PUBLISHED = new ConcurrentHashMap<>();
    private static final Map<String, AtomicLong> REVISIONS = new ConcurrentHashMap<>();

    private TscRailGraphBridge() {}

    public static void capture(Simulator simulator) {
        // TSC stores dimensions as "namespace/path" (for example minecraft/overworld),
        // while Minecraft callers use Identifier.toString() ("namespace:path").
        // Normalize at the bridge boundary so capture and lookup share one key format.
        String dimension = normalizeDimension(simulator.dimension);
        long now = System.nanoTime();
        Published previous = PUBLISHED.get(dimension);
        if (previous != null && now - previous.capturedAtNanos < REFRESH_NANOS) return;
        if (simulator.rails.size() > MAX_RAILS) {
            PUBLISHED.put(simulator.dimension, new Published(null, now, "TSC rail graph exceeds safety limit"));
            return;
        }
        try {
            List<RailGraphEdge> edges = new ArrayList<>(simulator.rails.size());
            for (Rail rail : simulator.rails) {
                if (!rail.isValid()) continue;
                RailNodeId[] endpoints = parseEndpoints(rail.getHexId());
                List<Vec3> geometry = sampleGeometry(rail, endpoints);
                RailEdgeId id = RailEdgeId.of(endpoints[0], endpoints[1]);
                edges.add(new RailGraphEdge(id, endpoints[0], endpoints[1],
                        rail.isPlatform(), rail.isSiding(), false, geometry));
            }
            edges.sort(Comparator.comparing(edge -> edge.id().value()));
            String signature = signature(edges);
            if (previous != null && previous.snapshot != null && signature.equals(previous.signature())) {
                PUBLISHED.put(simulator.dimension, new Published(previous.snapshot, now, ""));
                return;
            }
            long revision = REVISIONS.computeIfAbsent(simulator.dimension, ignored -> new AtomicLong()).incrementAndGet();
            RailGraphSnapshot snapshot = new RailGraphSnapshot(dimension, revision, edges);
            PUBLISHED.put(simulator.dimension, new Published(snapshot, now, ""));
        } catch (RuntimeException exception) {
            PUBLISHED.put(simulator.dimension, new Published(null, now,
                    "TSC rail graph geometry could not be decoded: " + exception.getMessage()));
        }
    }

    private static List<Vec3> sampleGeometry(Rail rail, RailNodeId[] endpoints) {
        double length = rail.railMath.getLength();
        if (!Double.isFinite(length) || length <= 0) throw new IllegalArgumentException("Invalid TSC rail length");
        int count = Math.max(2, Math.min(MAX_GEOMETRY_SAMPLES, (int) Math.ceil(length / 2.5) + 1));
        List<Vec3> samples = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double distance = length * i / (count - 1);
            var position = rail.railMath.getPosition(distance, false);
            samples.add(new Vec3(position.x(), position.y(), position.z()));
        }
        Vec3 firstNode = endpoints[0].center(), secondNode = endpoints[1].center();
        if (distanceSquared(samples.get(0), secondNode) + distanceSquared(samples.get(samples.size() - 1), firstNode)
                < distanceSquared(samples.get(0), firstNode) + distanceSquared(samples.get(samples.size() - 1), secondNode)) {
            Collections.reverse(samples);
        }
        return List.copyOf(samples);
    }

    private static double distanceSquared(Vec3 a, Vec3 b) {
        double dx = a.x() - b.x(), dy = a.y() - b.y(), dz = a.z() - b.z();
        return dx * dx + dy * dy + dz * dz;
    }

    public static Optional<RailGraphSnapshot> snapshot(String dimension) {
        Published value = PUBLISHED.get(normalizeDimension(dimension));
        if (value == null || value.snapshot == null
                || System.nanoTime() - value.capturedAtNanos > MAX_GRAPH_STALE_NANOS) return Optional.empty();
        return Optional.of(value.snapshot);
    }

    public static String status(String dimension) {
        Published value = PUBLISHED.get(normalizeDimension(dimension));
        if (value == null) return "TSC rail graph has not been captured";
        if (System.nanoTime() - value.capturedAtNanos > MAX_GRAPH_STALE_NANOS)
            return "TSC rail graph snapshot is stale; waiting for a fresh simulator tick";
        return value.error;
    }

    /**
     * Converts either TSC's namespace/path representation or Minecraft's
     * namespace:path representation to Minecraft's canonical Identifier string.
     */
    static String normalizeDimension(String dimension) {
        if (dimension == null || dimension.isBlank()) {
            throw new IllegalArgumentException("Dimension identifier is blank");
        }
        int colon = dimension.indexOf(':');
        if (colon >= 0) {
            if (colon == 0 || colon == dimension.length() - 1 || dimension.indexOf(':', colon + 1) >= 0) {
                throw new IllegalArgumentException("Invalid Minecraft dimension identifier: " + dimension);
            }
            return dimension;
        }
        int slash = dimension.indexOf('/');
        if (slash <= 0 || slash == dimension.length() - 1) {
            throw new IllegalArgumentException("Invalid TSC dimension identifier: " + dimension);
        }
        return dimension.substring(0, slash) + ":" + dimension.substring(slash + 1);
    }

    public static void clear() {
        PUBLISHED.clear();
        REVISIONS.clear();
    }

    private static RailNodeId[] parseEndpoints(String hexId) {
        String[] parts = hexId.split("-", -1);
        if (parts.length != 6) throw new IllegalArgumentException("Expected six hexadecimal endpoint coordinates");
        long[] values = new long[6];
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].isEmpty() || parts[i].length() > 16) throw new IllegalArgumentException("Invalid rail endpoint coordinate");
            values[i] = Long.parseUnsignedLong(parts[i], 16);
        }
        return new RailNodeId[]{new RailNodeId(values[0], values[1], values[2]),
                new RailNodeId(values[3], values[4], values[5])};
    }

    private static String signature(List<RailGraphEdge> edges) {
        StringBuilder builder = new StringBuilder(edges.size() * 40);
        for (RailGraphEdge edge : edges) {
            builder.append(edge.id().value()).append(';');
            for (Vec3 point : edge.geometry()) builder.append(point.x()).append(',')
                    .append(point.y()).append(',').append(point.z()).append(';');
        }
        return digest(builder.toString()) + ":" + edges.size();
    }

    private static String digest(String value) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private record Published(RailGraphSnapshot snapshot, long capturedAtNanos, String error) {
        private String signature() { return snapshot == null ? "" : TscRailGraphBridge.signature(new ArrayList<>(snapshot.edges())); }
    }
}
