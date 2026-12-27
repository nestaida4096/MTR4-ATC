package dev.nestaida.mtr4atc.common;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class DynamicSignalProfileTest {
    @Test void sortsBandsAndSelectsInclusiveDistanceRanges() {
        DynamicSignalProfile profile = new DynamicSignalProfile(List.of(
                new DistanceSignalBand(500, 30),
                new DistanceSignalBand(100, 10),
                new DistanceSignalBand(250, 20)), 40, -1);
        assertEquals(10, profile.select(100));
        assertEquals(20, profile.select(Math.nextUp(100.0)));
        assertEquals(20, profile.select(250));
        assertEquals(30, profile.select(500));
        assertEquals(40, profile.select(Math.nextUp(500.0)));
    }

    @Test void unknownOrInvalidObservationUsesSafeValue() {
        DynamicSignalProfile profile = new DynamicSignalProfile(
                List.of(new DistanceSignalBand(100, 1)), 2, -99);
        assertEquals(-99, profile.select(Double.NaN));
        assertEquals(-99, profile.select(-1));
        assertEquals(-99, profile.select(Double.NEGATIVE_INFINITY));
    }

    @Test void explicitClearObservationUsesClearValue() {
        DynamicSignalProfile profile = new DynamicSignalProfile(
                List.of(new DistanceSignalBand(100, 1)), 2, -99);
        assertEquals(2, profile.select(Double.POSITIVE_INFINITY));
    }

    @Test void rejectsInvalidOrAmbiguousBands() {
        assertThrows(IllegalArgumentException.class,
                () -> new DynamicSignalProfile(List.of(), 0, -1));
        assertThrows(IllegalArgumentException.class,
                () -> new DynamicSignalProfile(List.of(
                        new DistanceSignalBand(100, 1), new DistanceSignalBand(100, 2)), 0, -1));
        assertThrows(IllegalArgumentException.class,
                () -> new DistanceSignalBand(Double.NaN, 1));
    }

    @Test void preservesFullSignedIntegerRange() {
        DynamicSignalProfile profile = new DynamicSignalProfile(
                List.of(new DistanceSignalBand(10, Integer.MIN_VALUE)),
                Integer.MAX_VALUE, 0);
        assertEquals(Integer.MIN_VALUE, profile.select(10));
        assertEquals(Integer.MAX_VALUE, profile.select(Math.nextUp(10.0)));
        assertEquals(0, profile.select(Double.NaN));
    }

    @Test void rejectsInfiniteAndNonPositiveBandLimits() {
        assertThrows(IllegalArgumentException.class, () -> new DistanceSignalBand(Double.POSITIVE_INFINITY, 1));
        assertThrows(IllegalArgumentException.class, () -> new DistanceSignalBand(0, 1));
        assertThrows(IllegalArgumentException.class, () -> new DistanceSignalBand(-1, 1));
    }
}
