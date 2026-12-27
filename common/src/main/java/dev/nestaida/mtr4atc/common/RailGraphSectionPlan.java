package dev.nestaida.mtr4atc.common;

import java.util.List;
import java.util.Set;

/** A validated section draft and the virtual transponder anchors inferred at its boundaries. */
public record RailGraphSectionPlan(String sectionId, String dimension, long graphRevision,
                                   Set<RailEdgeId> edges, List<EntryAnchor> entryAnchors,
                                   List<String> warnings) {
    public RailGraphSectionPlan {
        edges = Set.copyOf(edges);
        entryAnchors = List.copyOf(entryAnchors);
        warnings = List.copyOf(warnings);
    }
    public record EntryAnchor(String transponderId, RailNodeId node, int externalConnections,
                              RailEdgeId approachEdge) {
        public EntryAnchor(String transponderId, RailNodeId node, int externalConnections) {
            this(transponderId, node, externalConnections, null);
        }
    }
}
