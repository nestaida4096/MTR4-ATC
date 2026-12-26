package dev.nestaida.mtr4atc.common;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RailGraphSnapshotTest {
    @Test void graphIsImmutableAndProvidesNodeAdjacency() {
        RailNodeId a = new RailNodeId(1, 2, 3);
        RailNodeId b = new RailNodeId(4, 5, 6);
        RailEdgeId id = RailEdgeId.of(a, b);
        RailGraphSnapshot graph = new RailGraphSnapshot("minecraft:overworld", 1,
                List.of(new RailGraphEdge(id, a, b, false, false, false)));
        assertEquals(1, graph.nodeDegree(a));
        assertEquals(1, graph.nodeDegree(b));
        assertTrue(graph.containsAll(List.of(id)));
        assertThrows(UnsupportedOperationException.class, () -> graph.edges().clear());
    }

    @Test void duplicateEdgesAreRejected() {
        RailNodeId a = new RailNodeId(1, 2, 3);
        RailNodeId b = new RailNodeId(4, 5, 6);
        RailGraphEdge edge = new RailGraphEdge(RailEdgeId.of(a, b), a, b, false, false, false);
        assertThrows(IllegalArgumentException.class,
                () -> new RailGraphSnapshot("minecraft:overworld", 1, List.of(edge, edge)));
    }
}
