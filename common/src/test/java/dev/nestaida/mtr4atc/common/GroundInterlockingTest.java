package dev.nestaida.mtr4atc.common;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class GroundInterlockingTest {
    @Test
    void reservesAllSectionsAtomicallyAndRejectsConflicts() {
        GroundInterlocking interlocking = new GroundInterlocking();
        BlockSectionId a = new BlockSectionId("A");
        BlockSectionId b = new BlockSectionId("B");
        interlocking.register(a);
        interlocking.register(b);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();

        assertTrue(interlocking.reserve(List.of(a, b), first));
        assertFalse(interlocking.reserve(List.of(b), second));
        assertEquals(BlockSectionState.RESERVED, interlocking.get(a).state());
        assertEquals(first, interlocking.get(b).reservationOwner());
    }

    @Test
    void occupiedSectionsCannotBeReservedAndReleaseOnlyAffectsOwner() {
        GroundInterlocking interlocking = new GroundInterlocking();
        BlockSectionId section = new BlockSectionId("C");
        interlocking.register(section);
        interlocking.setOccupied(section, true);

        assertFalse(interlocking.reserve(List.of(section), UUID.randomUUID()));
        assertEquals(BlockSectionState.OCCUPIED, interlocking.get(section).state());

        interlocking.setOccupied(section, false);
        UUID owner = UUID.randomUUID();
        assertTrue(interlocking.reserve(List.of(section), owner));
        interlocking.release(UUID.randomUUID());
        assertEquals(owner, interlocking.get(section).reservationOwner());
        interlocking.release(owner);
        assertEquals(BlockSectionState.CLEAR, interlocking.get(section).state());
    }

    @Test
    void outOfServiceSectionCannotBeReserved() {
        GroundInterlocking interlocking = new GroundInterlocking();
        BlockSectionId section = new BlockSectionId("D");
        interlocking.register(section);
        interlocking.setOutOfService(section, true);

        assertFalse(interlocking.reserve(List.of(section), UUID.randomUUID()));
        assertEquals(BlockSectionState.OUT_OF_SERVICE, interlocking.get(section).state());
    }
}
