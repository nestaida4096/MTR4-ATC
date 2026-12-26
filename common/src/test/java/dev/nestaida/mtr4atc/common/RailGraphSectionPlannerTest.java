package dev.nestaida.mtr4atc.common;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class RailGraphSectionPlannerTest {
    private final RailNodeId a = new RailNodeId(0, 64, 0);
    private final RailNodeId b = new RailNodeId(10, 64, 0);
    private final RailNodeId c = new RailNodeId(20, 64, 0);
    private final RailNodeId d = new RailNodeId(10, 64, 10);
    private final RailEdgeId ab = RailEdgeId.of(a, b);
    private final RailEdgeId bc = RailEdgeId.of(b, c);
    private final RailEdgeId bd = RailEdgeId.of(b, d);

    private RailGraphSnapshot graph() {
        return new RailGraphSnapshot("minecraft:overworld", 7, List.of(
                new RailGraphEdge(ab, a, b, false, false, true),
                new RailGraphEdge(bc, b, c, false, false, true),
                new RailGraphEdge(bd, b, d, false, false, true)));
    }

    @Test void edgeIdentityIsIndependentOfDirection() {
        assertEquals(RailEdgeId.of(a, b), RailEdgeId.of(b, a));
        assertEquals(ab.value(), RailEdgeId.of(b, a).value());
    }

    @Test void connectedSelectionGetsBoundaryAnchorsAndBranchWarning() {
        RailGraphSectionPlan plan = RailGraphSectionPlanner.plan(graph(), Set.of(ab, bc));
        assertEquals(2, plan.entryAnchors().size());
        assertTrue(plan.warnings().stream().anyMatch(value -> value.contains("Branch boundary")));
        assertEquals(7, plan.graphRevision());
    }

    @Test void disconnectedSelectionIsRejected() {
        RailNodeId x = new RailNodeId(100, 64, 0);
        RailNodeId y = new RailNodeId(110, 64, 0);
        RailEdgeId xy = RailEdgeId.of(x, y);
        RailGraphSnapshot withIsland = new RailGraphSnapshot("minecraft:overworld", 8, List.of(
                new RailGraphEdge(ab, a, b, false, false, true),
                new RailGraphEdge(xy, x, y, false, false, true)));
        assertThrows(IllegalArgumentException.class, () -> RailGraphSectionPlanner.plan(withIsland, Set.of(ab, xy)));
    }

    @Test void staleSelectionIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> RailGraphSectionPlanner.plan(graph(), Set.of(RailEdgeId.of(new RailNodeId(1, 1, 1), new RailNodeId(2, 2, 2)))));
    }

    @Test void duplicateSelectionIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> RailGraphSectionPlanner.plan(graph(), List.of(ab, ab)));
    }
}
