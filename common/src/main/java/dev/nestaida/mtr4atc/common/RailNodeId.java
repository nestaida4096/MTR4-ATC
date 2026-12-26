package dev.nestaida.mtr4atc.common;

import java.util.Objects;

/** Stable TSC rail-node identity derived from its persisted integer block coordinates. */
public record RailNodeId(long x, long y, long z) implements Comparable<RailNodeId> {
    public String value() { return x + "," + y + "," + z; }
    public Vec3 center() { return new Vec3(x + 0.5, y + 0.5, z + 0.5); }
    @Override public int compareTo(RailNodeId other) {
        int c = Long.compare(x, other.x);
        if (c == 0) c = Long.compare(y, other.y);
        if (c == 0) c = Long.compare(z, other.z);
        return c;
    }
    public static RailNodeId parse(String value) {
        Objects.requireNonNull(value);
        String[] parts = value.split(",", -1);
        if (parts.length != 3) throw new IllegalArgumentException("Invalid rail node identity");
        try { return new RailNodeId(Long.parseLong(parts[0]), Long.parseLong(parts[1]), Long.parseLong(parts[2])); }
        catch (NumberFormatException exception) { throw new IllegalArgumentException("Invalid rail node identity", exception); }
    }
}
