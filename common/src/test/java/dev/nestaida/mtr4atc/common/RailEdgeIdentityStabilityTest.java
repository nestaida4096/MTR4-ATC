package dev.nestaida.mtr4atc.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RailEdgeIdentityStabilityTest {
    @Test
    void endpointOrderDoesNotChangePersistedIdentity() {
        RailNodeId first = new RailNodeId(-120, 64, 900);
        RailNodeId second = new RailNodeId(240, 70, -300);
        RailEdgeId forward = RailEdgeId.of(first, second);
        RailEdgeId reverse = RailEdgeId.of(second, first);
        assertEquals(forward, reverse);
        assertEquals(forward.value(), reverse.value());
    }

    @Test
    void canonicalIdentityRoundTripsAcrossGraphRebuilds() {
        RailNodeId first = new RailNodeId(-120, 64, 900);
        RailNodeId second = new RailNodeId(240, 70, -300);
        String persisted = RailEdgeId.of(first, second).value();
        assertEquals(RailEdgeId.of(first, second), RailEdgeId.parse(persisted));
        assertEquals(persisted, RailEdgeId.parse(persisted).value());
    }

    @Test
    void malformedOrSelfLoopIdentityIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> RailEdgeId.parse("bad|identity|value"));
        RailNodeId node = new RailNodeId(1, 2, 3);
        assertThrows(IllegalArgumentException.class, () -> RailEdgeId.of(node, node));
    }
}
