package dev.nestaida.mtr4atc.common;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OccupancyDistanceAccumulatorTest {
    @Test void combinesMultipleContiguousPathSegmentsInRouteOrder() {
        var observation = new OccupancyDistanceAccumulator(100, 100);
        observation.observeSegment(100, 150, Double.POSITIVE_INFINITY);
        observation.observeSegment(150, 200, 12);
        assertEquals(62, observation.result());
    }

    @Test void findsNearestObservationAcrossSegments() {
        var observation = new OccupancyDistanceAccumulator(0, 100);
        observation.observeSegment(0, 40, 20);
        observation.observeSegment(40, 100, 5);
        assertEquals(45, observation.result());
    }

    @Test void exactSearchHorizonCoverageCanProveClear() {
        var observation = new OccupancyDistanceAccumulator(10, 50);
        observation.observeSegment(10, 30, Double.POSITIVE_INFINITY);
        observation.observeSegment(30, 60, Double.POSITIVE_INFINITY);
        assertEquals(Double.POSITIVE_INFINITY, observation.result());
    }

    @Test void pathEndingBeforeSearchHorizonIsUnknown() {
        var observation = new OccupancyDistanceAccumulator(0, 100);
        observation.observeSegment(0, 99.99, Double.POSITIVE_INFINITY);
        assertTrue(Double.isNaN(observation.result()));
    }

    @Test void gapsAndOutOfOrderSegmentsAreUnknown() {
        var gap = new OccupancyDistanceAccumulator(0, 100);
        gap.observeSegment(0, 40, Double.POSITIVE_INFINITY);
        gap.observeSegment(41, 100, Double.POSITIVE_INFINITY);
        assertTrue(Double.isNaN(gap.result()));

        var outOfOrder = new OccupancyDistanceAccumulator(0, 100);
        outOfOrder.observeSegment(50, 100, Double.POSITIVE_INFINITY);
        assertTrue(Double.isNaN(outOfOrder.result()));
    }

    @Test void missingOrInvalidSegmentObservationIsUnknown() {
        var missing = new OccupancyDistanceAccumulator(0, 10);
        missing.observeSegment(0, 10, Double.NaN);
        assertTrue(Double.isNaN(missing.result()));

        var negative = new OccupancyDistanceAccumulator(0, 10);
        negative.observeSegment(0, 10, -2);
        assertTrue(Double.isNaN(negative.result()));
    }

    @Test void rejectsInvalidSearchWindowAndDistanceBeyondSegment() {
        assertThrows(IllegalArgumentException.class, () -> new OccupancyDistanceAccumulator(0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new OccupancyDistanceAccumulator(Double.NaN, 10));
        var invalid = new OccupancyDistanceAccumulator(0, 10);
        invalid.observeSegment(0, 10, 11);
        assertTrue(Double.isNaN(invalid.result()));
    }
}
