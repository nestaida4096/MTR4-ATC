package dev.nestaida.mtr4atc.common;

import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SignalOutputTableTest {
    private GroundBlockSection section(BlockSectionState state) {
        return new GroundBlockSection(new BlockSectionId("S1"), state,
                state == BlockSectionState.RESERVED ? java.util.UUID.randomUUID() : null);
    }

    @Test
    void selectsConfiguredOpaqueSignedIntegerPerAspect() {
        Map<SignalAspect, SignalValue> values = new EnumMap<>(SignalAspect.class);
        values.put(SignalAspect.STOP, new SignalValue(Integer.MIN_VALUE));
        values.put(SignalAspect.CAUTION, new SignalValue(-7));
        values.put(SignalAspect.PROCEED, new SignalValue(Integer.MAX_VALUE));
        var table = new SignalOutputTable(values);

        assertEquals(Integer.MIN_VALUE, table.select(SignalAspect.STOP, true, section(BlockSectionState.CLEAR)).value());
        assertEquals(-7, table.select(SignalAspect.CAUTION, true, section(BlockSectionState.OCCUPIED)).value());
        assertEquals(Integer.MAX_VALUE, table.select(SignalAspect.PROCEED, true, section(BlockSectionState.RESERVED)).value());
    }

    @Test
    void missingAspectDisabledAndOutOfServiceFailSafeToZero() {
        var table = new SignalOutputTable(Map.of(SignalAspect.PROCEED, new SignalValue(91)));

        assertEquals(0, table.select(SignalAspect.STOP, true, section(BlockSectionState.CLEAR)).value());
        assertEquals(0, table.select(SignalAspect.PROCEED, false, section(BlockSectionState.CLEAR)).value());
        assertEquals(0, table.select(SignalAspect.PROCEED, true, section(BlockSectionState.OUT_OF_SERVICE)).value());
    }

    @Test
    void configurationIsDefensivelyCopiedAndImmutable() {
        Map<SignalAspect, SignalValue> values = new EnumMap<>(SignalAspect.class);
        values.put(SignalAspect.PROCEED, new SignalValue(5));
        var table = new SignalOutputTable(values);
        values.put(SignalAspect.PROCEED, new SignalValue(99));

        assertEquals(5, table.select(SignalAspect.PROCEED, true, section(BlockSectionState.CLEAR)).value());
        assertThrows(UnsupportedOperationException.class,
                () -> table.outputs().put(SignalAspect.STOP, new SignalValue(0)));
    }
}
