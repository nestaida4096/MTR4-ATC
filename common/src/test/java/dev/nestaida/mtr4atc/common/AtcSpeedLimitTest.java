package dev.nestaida.mtr4atc.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AtcSpeedLimitTest {
    @Test
    void convertsKilometersPerHourToMtrMetersPerMillisecond() {
        assertEquals(0.006944444444444444, AtcSpeedLimit.kmhToMetersPerMillisecond(25.0), 1.0E-15);
        assertEquals(0.027777777777777776, AtcSpeedLimit.kmhToMetersPerMillisecond(100.0), 1.0E-15);
        assertEquals(0.0, AtcSpeedLimit.kmhToMetersPerMillisecond(0.0));
    }

    @Test
    void capsMtrTargetWithoutOverridingEmergencyBraking() {
        assertEquals(0.006944444444444444,
                AtcSpeedLimit.clampSpeedTarget(0.02, AtcSpeedLimit.kmhToMetersPerMillisecond(25.0)), 1.0E-15);
        assertEquals(0.004,
                AtcSpeedLimit.clampSpeedTarget(0.004, 0.006944444444444444), 1.0E-15);
        assertEquals(-1.0, AtcSpeedLimit.clampSpeedTarget(-1.0, 0.006944444444444444));
    }

    @Test
    void clampsSpeedAndCompensatesExcessDistance() {
        AtcSpeedLimit.Result result = AtcSpeedLimit.clamp(0.02, 100.0, 50L, 0.01);
        assertEquals(0.01, result.speedMetersPerMillisecond(), 1.0E-12);
        assertEquals(99.5, result.railProgress(), 1.0E-12);
    }

    @Test
    void missingTargetClearsTheLimit() {
        assertNull(AtcSpeedLimit.kmhToMetersPerMillisecondOrNull(null));
        assertEquals(0.01, AtcSpeedLimit.kmhToMetersPerMillisecondOrNull(36.0), 1.0E-15);
    }

    @Test
    void leavesMtrSpeedUntouchedWhenItIsAlreadyLowerOrLimitIsCleared() {
        assertEquals(new AtcSpeedLimit.Result(0.005, 10.0),
                AtcSpeedLimit.clamp(0.005, 10.0, 50L, 0.01));
        assertEquals(new AtcSpeedLimit.Result(0.02, 10.0),
                AtcSpeedLimit.clamp(0.02, 10.0, 50L, null));
    }

    @Test
    void rejectsInvalidKilometersPerHour() {
        assertThrows(IllegalArgumentException.class, () -> AtcSpeedLimit.kmhToMetersPerMillisecond(-1));
        assertThrows(IllegalArgumentException.class, () -> AtcSpeedLimit.kmhToMetersPerMillisecond(Double.NaN));
    }
}
