package dev.nestaida.mtr4atc.common;

import java.nio.charset.StandardCharsets;
import java.util.*;

/** Pure graph algorithms for validating selected rails and deriving virtual section-entry anchors. */
public final class RailGraphSectionPlanner {
    private RailGraphSectionPlanner() {}

    public static RailGraphSectionPlan plan(RailGraphSnapshot graph, Collection<RailEdgeId> selected) {
        Objects.requireNonNull(graph);
        if (selected == null || selected.isEmpty()) throw new IllegalArgumentException("Select at least one rail");
        if (selected.size() > 8192) throw new IllegalArgumentException("Selection exceeds 8192 rails");
        Set<RailEdgeId> edges = new TreeSet<>(selected);
        if (edges.size() != selected.size()) throw new IllegalArgumentException("A rail was selected more than once");
        if (!graph.containsAll(edges)) throw new IllegalArgumentException("The rail graph changed; refresh the map and select again");

        Set<RailNodeId> selectedNodes = new TreeSet<>();
        for (RailEdgeId id : edges) {
            RailGraphEdge edge = graph.edge(id).orElseThrow();
            selectedNodes.add(edge.first());
            selectedNodes.add(edge.second());
        }
        ensureConnected(graph, edges, selectedNodes);

        String sectionId = "railsec-" + UUID.randomUUID().toString().replace("-", "");
        List<RailGraphSectionPlan.EntryAnchor> anchors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        for (RailNodeId node : selectedNodes) {
            int selectedDegree = 0;
            for (RailEdgeId connected : graph.connectedEdges(node)) if (edges.contains(connected)) selectedDegree++;
            List<RailEdgeId> external = graph.connectedEdges(node).stream()
                    .filter(connected -> !edges.contains(connected)).sorted().toList();
            if (selectedDegree == 0 || external.isEmpty()) continue;
            for (RailEdgeId approachEdge : external) {
                String stableAnchor = graph.dimension() + "|" + sectionId + "|" + node.value()
                        + "|" + approachEdge.value();
                String transponderId = "vtx-" + UUID.nameUUIDFromBytes(stableAnchor.getBytes(StandardCharsets.UTF_8))
                        .toString().replace("-", "");
                anchors.add(new RailGraphSectionPlan.EntryAnchor(transponderId, node, external.size(), approachEdge));
            }
            if (external.size() > 1) {
                warnings.add("Boundary at " + node.value() + " has " + external.size()
                        + " external approaches; separate direction-filtered entry triggers were generated");
            }
        }
        anchors.sort(Comparator.comparing(anchor -> anchor.node()));
        if (anchors.isEmpty()) warnings.add("No external entry rail was found; automatic transponder placement is unavailable");
        return new RailGraphSectionPlan(sectionId, graph.dimension(), graph.revision(), edges, anchors, warnings);
    }

    private static void ensureConnected(RailGraphSnapshot graph, Set<RailEdgeId> selected, Set<RailNodeId> nodes) {
        RailNodeId start = nodes.iterator().next();
        Set<RailNodeId> visited = new HashSet<>();
        Deque<RailNodeId> pending = new ArrayDeque<>();
        pending.add(start);
        while (!pending.isEmpty()) {
            RailNodeId node = pending.removeFirst();
            if (!visited.add(node)) continue;
            for (RailEdgeId edgeId : graph.connectedEdges(node)) {
                if (!selected.contains(edgeId)) continue;
                RailGraphEdge edge = graph.edge(edgeId).orElseThrow();
                pending.add(edge.first().equals(node) ? edge.second() : edge.first());
            }
        }
        if (!visited.containsAll(nodes)) throw new IllegalArgumentException("Selected rails must form one connected section");
    }
}
