package dev.nestaida.mtr4atc.common;

import java.util.Objects;

/** Direction-independent stable identity for a TSC rail between two persisted node positions. */
public record RailEdgeId(RailNodeId first, RailNodeId second) implements Comparable<RailEdgeId> {
    public RailEdgeId {
        Objects.requireNonNull(first);
        Objects.requireNonNull(second);
        if (first.equals(second)) throw new IllegalArgumentException("A rail edge must connect two different nodes");
        if (first.compareTo(second) > 0) {
            RailNodeId swap = first;
            first = second;
            second = swap;
        }
    }
    public String value() { return first.value() + "|" + second.value(); }
    @Override public int compareTo(RailEdgeId other) {
        int c = first.compareTo(other.first);
        return c == 0 ? second.compareTo(other.second) : c;
    }
    public static RailEdgeId of(RailNodeId a, RailNodeId b) { return new RailEdgeId(a, b); }
    public static RailEdgeId parse(String value) {
        Objects.requireNonNull(value);
        String[] parts = value.split("\\|", -1);
        if (parts.length != 2) throw new IllegalArgumentException("Invalid rail edge identity");
        return new RailEdgeId(RailNodeId.parse(parts[0]), RailNodeId.parse(parts[1]));
    }
}
