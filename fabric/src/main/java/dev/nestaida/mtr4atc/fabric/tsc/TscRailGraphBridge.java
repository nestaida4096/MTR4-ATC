package dev.nestaida.mtr4atc.fabric.tsc;

import dev.nestaida.mtr4atc.common.*;
import org.mtr.core.data.Rail;
import org.mtr.core.simulation.Simulator;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Copies TSC's already-loaded, persisted rail graph. This class never accesses Minecraft worlds,
 * chunks, block states, or chunk-loading APIs.
 */
public final class TscRailGraphBridge {
    private static final int MAX_RAILS = 250_000;
    private static final long REFRESH_NANOS = 1_000_000_000L;
    private static final Map<String, Published> PUBLISHED = new ConcurrentHashMap<>();
    private static final Map<String, AtomicLong> REVISIONS = new ConcurrentHashMap<>();

    private TscRailGraphBridge() {}

    public static void capture(Simulator simulator) {
        long now = System.nanoTime();
        Published previous = PUBLISHED.get(simulator.dimension);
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
                RailEdgeId id = RailEdgeId.of(endpoints[0], endpoints[1]);
                edges.add(new RailGraphEdge(id, endpoints[0], endpoints[1], false, false, false));
            }
            edges.sort(Comparator.comparing(edge -> edge.id().value()));
            String signature = signature(edges);
            if (previous != null && previous.snapshot != null && signature.equals(previous.signature())) {
                PUBLISHED.put(simulator.dimension, new Published(previous.snapshot, now, ""));
                return;
            }
            long revision = REVISIONS.computeIfAbsent(simulator.dimension, ignored -> new AtomicLong()).incrementAndGet();
            RailGraphSnapshot snapshot = new RailGraphSnapshot(simulator.dimension, revision, edges);
            PUBLISHED.put(simulator.dimension, new Published(snapshot, now, ""));
        } catch (RuntimeException exception) {
            PUBLISHED.put(simulator.dimension, new Published(null, now,
                    "TSC rail graph identity could not be decoded: " + exception.getMessage()));
        }
    }

    public static Optional<RailGraphSnapshot> snapshot(String dimension) {
        Published value = PUBLISHED.get(dimension);
        return value == null ? Optional.empty() : Optional.ofNullable(value.snapshot);
    }

    public static String status(String dimension) {
        Published value = PUBLISHED.get(dimension);
        return value == null ? "TSC rail graph has not been captured" : value.error;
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
        for (RailGraphEdge edge : edges) builder.append(edge.id().value()).append(';');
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
        private String signature() {
            if (snapshot == null) return "";
            StringBuilder builder = new StringBuilder(snapshot.edges().size() * 40);
            for (RailGraphEdge edge : snapshot.edges()) builder.append(edge.id().value()).append(';');
            return digest(builder.toString()) + ":" + snapshot.edges().size();
        }
    }
}
