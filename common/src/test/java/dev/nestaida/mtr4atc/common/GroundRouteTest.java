package dev.nestaida.mtr4atc.common;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class GroundRouteTest {
    @Test
    void conflictingRoutesCannotBeReservedByDifferentVehicles() {
        GroundInterlocking interlocking = new GroundInterlocking();
        BlockSectionId a = new BlockSectionId("A");
        BlockSectionId b = new BlockSectionId("B");
        interlocking.register(a);
        interlocking.register(b);
        interlocking.registerRoute(new GroundRoute("north", Set.of(a), Set.of("south")));
        interlocking.registerRoute(new GroundRoute("south", Set.of(b), Set.of("north")));
        UUID train1 = UUID.randomUUID();
        UUID train2 = UUID.randomUUID();

        assertTrue(interlocking.reserveRoute("north", train1));
        assertFalse(interlocking.reserveRoute("south", train2));
        assertFalse(interlocking.reserveRoute("south", train1));
        interlocking.release(train1);
        assertTrue(interlocking.reserveRoute("south", train2));
    }
}
