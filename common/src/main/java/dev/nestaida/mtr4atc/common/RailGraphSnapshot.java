package dev.nestaida.mtr4atc.common;

import java.util.*;

/** Immutable per-dimension TSC graph snapshot. It contains no Minecraft world/chunk references. */
public final class RailGraphSnapshot {
    private final String dimension;
    private final long revision;
    private final Map<RailEdgeId, RailGraphEdge> edges;
    private final Map<RailNodeId, Set<RailEdgeId>> adjacency;

    public RailGraphSnapshot(String dimension, long revision, Collection<RailGraphEdge> source) {
        if (dimension == null || dimension.isBlank()) throw new IllegalArgumentException("Dimension is required");
        if (revision < 0) throw new IllegalArgumentException("Revision must not be negative");
        this.dimension = dimension;
        this.revision = revision;
        Map<RailEdgeId, RailGraphEdge> edgeMap = new TreeMap<>();
        Map<RailNodeId, Set<RailEdgeId>> mutableAdjacency = new TreeMap<>();
        for (RailGraphEdge edge : source) {
            if (edgeMap.putIfAbsent(edge.id(), edge) != null) throw new IllegalArgumentException("Duplicate rail edge: " + edge.id().value());
            mutableAdjacency.computeIfAbsent(edge.first(), ignored -> new TreeSet<>()).add(edge.id());
            mutableAdjacency.computeIfAbsent(edge.second(), ignored -> new TreeSet<>()).add(edge.id());
        }
        Map<RailNodeId, Set<RailEdgeId>> frozen = new TreeMap<>();
        mutableAdjacency.forEach((node, connected) -> frozen.put(node, Collections.unmodifiableSet(new TreeSet<>(connected))));
        this.edges = Collections.unmodifiableMap(edgeMap);
        this.adjacency = Collections.unmodifiableMap(frozen);
    }

    public String dimension() { return dimension; }
    public long revision() { return revision; }
    public Collection<RailGraphEdge> edges() { return edges.values(); }
    public Optional<RailGraphEdge> edge(RailEdgeId id) { return Optional.ofNullable(edges.get(id)); }
    public Set<RailEdgeId> connectedEdges(RailNodeId node) { return adjacency.getOrDefault(node, Set.of()); }
    public Set<RailNodeId> nodes() { return adjacency.keySet(); }
    public int nodeDegree(RailNodeId node) { return connectedEdges(node).size(); }
    public boolean containsAll(Collection<RailEdgeId> ids) { return edges.keySet().containsAll(ids); }
}
