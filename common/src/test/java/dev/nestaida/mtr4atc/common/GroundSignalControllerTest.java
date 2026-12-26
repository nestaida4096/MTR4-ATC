package dev.nestaida.mtr4atc.common;

import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class GroundSignalControllerTest {
    @Test
    void occupancyAndRouteConflictChangeAspectOutput() {
        GroundInterlocking interlocking = new GroundInterlocking();
        BlockSectionId protectedSection = new BlockSectionId("A");
        BlockSectionId nextSection = new BlockSectionId("B");
        interlocking.register(protectedSection);
        interlocking.register(nextSection);
        SignalOutputTable table = new SignalOutputTable(Map.of(
                SignalAspect.STOP, new SignalValue(-10),
                SignalAspect.CAUTION, new SignalValue(20),
                SignalAspect.PROCEED, new SignalValue(30)));
        GroundSignalController controller = new GroundSignalController(interlocking, table);

        assertEquals(30, controller.output(protectedSection, nextSection, true, true).value());
        interlocking.setOccupied(nextSection, true);
        assertEquals(20, controller.output(protectedSection, nextSection, true, true).value());
        assertEquals(-10, controller.output(protectedSection, nextSection, true, false).value());
        interlocking.setOccupied(protectedSection, true);
        assertEquals(-10, controller.output(protectedSection, nextSection, true, true).value());
    }

    @Test
    void disabledAndOutOfServiceSignalsFailSafeToZero() {
        GroundInterlocking interlocking = new GroundInterlocking();
        BlockSectionId section = new BlockSectionId("C");
        interlocking.register(section);
        SignalOutputTable table = new SignalOutputTable(Map.of(SignalAspect.STOP, new SignalValue(-1),
                SignalAspect.PROCEED, new SignalValue(1)));
        GroundSignalController controller = new GroundSignalController(interlocking, table);
        assertEquals(0, controller.output(section, null, false, true).value());
        interlocking.setOutOfService(section, true);
        assertEquals(0, controller.output(section, null, true, true).value());
    }

    @Test
    void outOfServiceLookaheadProducesStopNotCaution() {
        GroundInterlocking interlocking = new GroundInterlocking();
        BlockSectionId protectedSection = new BlockSectionId("P");
        BlockSectionId nextSection = new BlockSectionId("N");
        interlocking.register(protectedSection);
        interlocking.register(nextSection);
        interlocking.setOutOfService(nextSection, true);
        SignalOutputTable table = new SignalOutputTable(Map.of(
                SignalAspect.STOP, new SignalValue(-10),
                SignalAspect.CAUTION, new SignalValue(20),
                SignalAspect.PROCEED, new SignalValue(30)));
        GroundSignalController controller = new GroundSignalController(interlocking, table);
        assertEquals(-10, controller.output(protectedSection, nextSection, true, true).value());
    }
}
