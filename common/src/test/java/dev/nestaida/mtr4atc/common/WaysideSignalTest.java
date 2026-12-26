package dev.nestaida.mtr4atc.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WaysideSignalTest {
    @Test
    void groundOutputRemainsOpaqueAndOutOfServiceForcesZero() {
        BlockSectionId id = new BlockSectionId("A");
        WaysideSignal signal = new WaysideSignal("S1", new SignalValue(Integer.MIN_VALUE), true);

        assertEquals(Integer.MIN_VALUE, signal.outputFor(
                new GroundBlockSection(id, BlockSectionState.CLEAR, null)).value());
        assertEquals(0, signal.outputFor(
                new GroundBlockSection(id, BlockSectionState.OUT_OF_SERVICE, null)).value());
    }
}
