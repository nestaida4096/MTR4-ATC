package dev.nestaida.mtr4atc.common;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class GeneratedRoutePlannerTest {
    private final RailNodeId a = new RailNodeId(0, 64, 0);
    private final RailNodeId b = new RailNodeId(10, 64, 0);
    private final RailNodeId c = new RailNodeId(20, 64, 0);
    private final RailNodeId d = new RailNodeId(20, 64, 10);
    private final RailNodeId approach = new RailNodeId(-10, 64, 0);
    private final RailEdgeId ab = RailEdgeId.of(a, b);
    private final RailEdgeId bc = RailEdgeId.of(b, c);
    private final RailEdgeId bd = RailEdgeId.of(b, d);
    private final RailEdgeId entryEdge = RailEdgeId.of(approach, a);

    private RailGraphSnapshot graph() {
        return new RailGraphSnapshot("minecraft:overworld", 4, List.of(
                new RailGraphEdge(entryEdge, approach, a, false, false, true),
                new RailGraphEdge(ab, a, b, false, false, true),
                new RailGraphEdge(bc, b, c, false, false, true),
                new RailGraphEdge(bd, b, d, false, false, true)));
    }

    private GeneratedRoutePlanner.SectionInput section(String id, RailEdgeId edge, List<GeneratedRoutePlanner.EntryInput> entries) {
        return new GeneratedRoutePlanner.SectionInput(id, true, Set.of(edge), entries);
    }

    @Test void twoWayBranchProducesTwoDirectionalAlternativesAndConflict() {
        var entry = new GeneratedRoutePlanner.EntryInput("entry-a", a, entryEdge);
        var routes = GeneratedRoutePlanner.generate(graph(), List.of(
                section("A", ab, List.of(entry)),
                section("B", bc, List.of()),
                section("C", bd, List.of())));
        assertEquals(2, routes.size());
        assertEquals(Set.of("B", "C"), Set.of(routes.get(0).sectionIds().get(1), routes.get(1).sectionIds().get(1)));
        assertTrue(routes.get(0).conflictingRouteIds().contains(routes.get(1).id()));
        assertNotEquals(routes.get(0).transponderId(), routes.get(1).transponderId());
    }

    @Test void threeWayBranchProducesThreeAlternatives() {
        RailNodeId e = new RailNodeId(20, 64, -10);
        RailEdgeId be = RailEdgeId.of(b, e);
        RailGraphSnapshot graph = new RailGraphSnapshot("minecraft:overworld", 5, List.of(
                new RailGraphEdge(entryEdge, approach, a, false, false, true),
                new RailGraphEdge(ab, a, b, false, false, true),
                new RailGraphEdge(bc, b, c, false, false, true),
                new RailGraphEdge(bd, b, d, false, false, true),
                new RailGraphEdge(be, b, e, false, false, true)));
        var routes = GeneratedRoutePlanner.generate(graph, List.of(
                section("A", ab, List.of(new GeneratedRoutePlanner.EntryInput("entry", a, entryEdge))),
                section("B", bc, List.of()), section("C", bd, List.of()), section("D", be, List.of())));
        assertEquals(3, routes.size());
    }

    @Test void linearChainIsFollowedInTravelOrder() {
        RailNodeId e = new RailNodeId(30, 64, 0);
        RailEdgeId ce = RailEdgeId.of(c, e);
        RailGraphSnapshot graph = new RailGraphSnapshot("minecraft:overworld", 6, List.of(
                new RailGraphEdge(entryEdge, approach, a, false, false, true),
                new RailGraphEdge(ab, a, b, false, false, true),
                new RailGraphEdge(bc, b, c, false, false, true),
                new RailGraphEdge(ce, c, e, false, false, true)));
        var routes = GeneratedRoutePlanner.generate(graph, List.of(
                section("A", ab, List.of(new GeneratedRoutePlanner.EntryInput("entry", a, entryEdge))),
                section("B", bc, List.of()), section("C", ce, List.of())));
        assertEquals(1, routes.size());
        assertEquals(List.of("A", "B", "C"), routes.get(0).sectionIds());
    }

    @Test void disconnectedSectionIsNotInventedAsNeighbor() {
        RailNodeId x = new RailNodeId(100, 64, 0), y = new RailNodeId(110, 64, 0);
        RailEdgeId xy = RailEdgeId.of(x, y);
        RailGraphSnapshot withIsland = new RailGraphSnapshot("minecraft:overworld", 4, List.of(
                new RailGraphEdge(entryEdge, approach, a, false, false, true),
                new RailGraphEdge(ab, a, b, false, false, true),
                new RailGraphEdge(bc, b, c, false, false, true),
                new RailGraphEdge(bd, b, d, false, false, true),
                new RailGraphEdge(xy, x, y, false, false, true)));
        var routes = GeneratedRoutePlanner.generate(withIsland, List.of(
                section("A", ab, List.of(new GeneratedRoutePlanner.EntryInput("entry", a, entryEdge))),
                section("island", xy, List.of())));
        assertEquals(1, routes.size());
        assertEquals(List.of("A"), routes.get(0).sectionIds());
    }

    @Test void deterministicAcrossRegenerationAndInputOrder() {
        var entry = new GeneratedRoutePlanner.EntryInput("entry-a", a, entryEdge);
        var first = GeneratedRoutePlanner.generate(graph(), List.of(
                section("A", ab, List.of(entry)), section("B", bc, List.of()), section("C", bd, List.of())));
        var second = GeneratedRoutePlanner.generate(graph(), List.of(
                section("C", bd, List.of()), section("B", bc, List.of()), section("A", ab, List.of(entry))));
        assertEquals(first, second);
    }

    @Test void sharedPhysicalApproachCreatesConflictAcrossDifferentEntryAnchors() {
        RailNodeId branchEnd = new RailNodeId(0, 64, 10);
        RailEdgeId secondSectionEdge = RailEdgeId.of(a, branchEnd);
        RailGraphSnapshot sharedApproach = new RailGraphSnapshot("minecraft:overworld", 14, List.of(
                new RailGraphEdge(entryEdge, approach, a, false, false, true),
                new RailGraphEdge(ab, a, b, false, false, true),
                new RailGraphEdge(secondSectionEdge, a, branchEnd, false, false, true)));
        var routes = GeneratedRoutePlanner.generate(sharedApproach, List.of(
                section("A", ab, List.of(new GeneratedRoutePlanner.EntryInput("entry-a", a, entryEdge))),
                section("B", secondSectionEdge, List.of(new GeneratedRoutePlanner.EntryInput("entry-b", a, entryEdge)))));
        assertEquals(2, routes.size());
        assertTrue(routes.get(0).conflictingRouteIds().contains(routes.get(1).id()));
    }

    @Test void unassignedConnectedRailFailsClosedInsteadOfInventingAnExit() {
        RailGraphSnapshot partial = new RailGraphSnapshot("minecraft:overworld", 15, List.of(
                new RailGraphEdge(entryEdge, approach, a, false, false, true),
                new RailGraphEdge(ab, a, b, false, false, true),
                new RailGraphEdge(bc, b, c, false, false, true)));
        assertThrows(IllegalArgumentException.class, () -> GeneratedRoutePlanner.generate(partial, List.of(
                section("A", ab, List.of(new GeneratedRoutePlanner.EntryInput("entry", a, entryEdge))))));
    }

    @Test void disabledAdjacentSectionBlocksRouteGeneration() {
        assertThrows(IllegalArgumentException.class, () -> GeneratedRoutePlanner.generate(graph(), List.of(
                section("A", ab, List.of(new GeneratedRoutePlanner.EntryInput("entry", a, entryEdge))),
                new GeneratedRoutePlanner.SectionInput("B", false, Set.of(bc), List.of()))));
    }

    @Test void missingRailFailsClosed() {
        RailEdgeId missing = RailEdgeId.of(new RailNodeId(300, 64, 0), new RailNodeId(310, 64, 0));
        assertThrows(IllegalArgumentException.class, () -> GeneratedRoutePlanner.generate(graph(),
                List.of(section("A", missing, List.of()))));
    }
}
