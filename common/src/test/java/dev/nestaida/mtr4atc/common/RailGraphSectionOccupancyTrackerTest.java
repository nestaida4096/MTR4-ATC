package dev.nestaida.mtr4atc.common;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RailGraphSectionOccupancyTrackerTest {
    @Test
    void projectsBogieOntoCurvedRailGeometryAndClearsAfterConsistLeaves() {
        RailNodeId first = new RailNodeId(0, 0, 0);
        RailNodeId second = new RailNodeId(20, 0, 0);
        RailGraphEdge edge = new RailGraphEdge(RailEdgeId.of(first, second), first, second,
                false, false, false,
                List.of(new Vec3(0.5, 0.5, 0.5), new Vec3(8, 2, 4), new Vec3(15, 2, 4),
                        new Vec3(20.5, 0.5, 0.5)));
        BlockSectionId section = new BlockSectionId("railsec-test");
        var geometry = new RailGraphSectionOccupancyTracker.SectionGeometry(section, List.of(edge), true);
        GroundInterlocking interlocking = new GroundInterlocking();
        RailGraphSectionOccupancyTracker tracker = new RailGraphSectionOccupancyTracker();

        VehicleSnapshot onRail = new VehicleSnapshot("minecraft:overworld", 7, true, false, true,
                8, 2, 4, List.of(), 1, List.of(new Vec3(8.1, 2.1, 4.1)));
        tracker.update(onRail, List.of(geometry), interlocking);
        assertTrue(interlocking.get(section).occupied());
        assertFalse(interlocking.reserve(Set.of(section), UUID.randomUUID()));

        VehicleSnapshot offRail = new VehicleSnapshot("minecraft:overworld", 7, true, false, true,
                100, 0, 100, List.of(), 2, List.of(new Vec3(100, 0, 100)));
        tracker.update(offRail, List.of(geometry), interlocking);
        assertFalse(interlocking.get(section).occupied());
        assertTrue(interlocking.reserve(Set.of(section), UUID.randomUUID()));
    }

    @Test
    void unavailableGraphSectionFailsClosedAndDoesNotBecomeReservable() {
        BlockSectionId section = new BlockSectionId("railsec-unavailable");
        var unavailable = new RailGraphSectionOccupancyTracker.SectionGeometry(section, List.of(), false);
        GroundInterlocking interlocking = new GroundInterlocking();
        RailGraphSectionOccupancyTracker tracker = new RailGraphSectionOccupancyTracker();
        VehicleSnapshot snapshot = new VehicleSnapshot("minecraft:overworld", 1, true, false, true,
                0, 0, 0, List.of(), 1, List.of(new Vec3(0, 0, 0)));

        tracker.update(snapshot, List.of(unavailable), interlocking);

        assertFalse(interlocking.isAvailable(section));
        assertFalse(interlocking.reserve(Set.of(section), UUID.randomUUID()));
    }



    @Test
    void disabledSectionStillTracksOccupancyAndCanOnlyBeReenabledWhenClear() {
        RailNodeId first = new RailNodeId(0, 0, 0);
        RailNodeId second = new RailNodeId(10, 0, 0);
        RailGraphEdge edge = new RailGraphEdge(RailEdgeId.of(first, second), first, second,
                false, false, false, List.of(first.center(), second.center()));
        BlockSectionId section = new BlockSectionId("railsec-disabled");
        var disabled = new RailGraphSectionOccupancyTracker.SectionGeometry(section, List.of(edge), false, true);
        GroundInterlocking interlocking = new GroundInterlocking();
        RailGraphSectionOccupancyTracker tracker = new RailGraphSectionOccupancyTracker();

        tracker.update(new VehicleSnapshot("minecraft:overworld", 81, true, false, true,
                4, 0.5, 0.5, List.of(), 1, List.of(new Vec3(4, 0.5, 0.5))),
                List.of(disabled), interlocking);
        assertTrue(interlocking.get(section).occupied());
        assertFalse(interlocking.isAvailable(section));
        assertFalse(interlocking.reserve(Set.of(section), UUID.randomUUID()));

        tracker.update(new VehicleSnapshot("minecraft:overworld", 81, true, false, true,
                100, 0.5, 100, List.of(), 2, List.of(new Vec3(100, 0.5, 100))),
                List.of(disabled), interlocking);
        assertFalse(interlocking.get(section).occupied());
        interlocking.setAvailable(section, true);
        assertTrue(interlocking.reserve(Set.of(section), UUID.randomUUID()));
    }

    @Test
    void graphUnloadRetainsOccupancyAndReloadReconcilesWithoutFalseClear() {
        RailNodeId first = new RailNodeId(0, 0, 0);
        RailNodeId second = new RailNodeId(10, 0, 0);
        RailGraphEdge edge = new RailGraphEdge(RailEdgeId.of(first, second), first, second,
                false, false, false, List.of(first.center(), second.center()));
        BlockSectionId section = new BlockSectionId("railsec-unload");
        var available = new RailGraphSectionOccupancyTracker.SectionGeometry(section, List.of(edge), true);
        var unavailable = new RailGraphSectionOccupancyTracker.SectionGeometry(section, List.of(), false);
        GroundInterlocking interlocking = new GroundInterlocking();
        RailGraphSectionOccupancyTracker tracker = new RailGraphSectionOccupancyTracker();
        VehicleSnapshot onRail = new VehicleSnapshot("minecraft:overworld", 44, true, false, true,
                4, 0.5, 0.5, List.of(), 1, List.of(new Vec3(4, 0.5, 0.5)));
        tracker.update(onRail, List.of(available), interlocking);
        assertTrue(interlocking.get(section).occupied());

        VehicleSnapshot movedWhileGraphUnavailable = new VehicleSnapshot("minecraft:overworld", 44, true, false, true,
                100, 0.5, 100, List.of(), 2, List.of(new Vec3(100, 0.5, 100)));
        tracker.update(movedWhileGraphUnavailable, List.of(unavailable), interlocking);
        assertTrue(interlocking.get(section).occupied(), "unavailable graph must not clear last known occupancy");
        assertFalse(interlocking.isAvailable(section));
        assertFalse(interlocking.reserve(Set.of(section), UUID.randomUUID()));

        tracker.update(movedWhileGraphUnavailable, List.of(available), interlocking);
        assertFalse(interlocking.get(section).occupied(), "fresh geometry and vehicle position allow safe reconciliation");
        assertTrue(interlocking.isAvailable(section));
        assertTrue(interlocking.reserve(Set.of(section), UUID.randomUUID()));
    }

    @Test
    void offRouteSnapshotCannotReleaseOccupancyWhileGraphIsUnavailable() {
        RailNodeId first = new RailNodeId(0, 0, 0);
        RailNodeId second = new RailNodeId(10, 0, 0);
        RailGraphEdge edge = new RailGraphEdge(RailEdgeId.of(first, second), first, second,
                false, false, false, List.of(first.center(), second.center()));
        BlockSectionId section = new BlockSectionId("railsec-offroute-unavailable");
        var available = new RailGraphSectionOccupancyTracker.SectionGeometry(section, List.of(edge), true);
        var unavailable = new RailGraphSectionOccupancyTracker.SectionGeometry(section, List.of(), false);
        GroundInterlocking interlocking = new GroundInterlocking();
        RailGraphSectionOccupancyTracker tracker = new RailGraphSectionOccupancyTracker();
        tracker.update(new VehicleSnapshot("minecraft:overworld", 19, true, false, true,
                4, 0.5, 0.5, List.of(), 1, List.of(new Vec3(4, 0.5, 0.5))),
                List.of(available), interlocking);
        assertTrue(interlocking.get(section).occupied());

        tracker.update(new VehicleSnapshot("minecraft:overworld", 19, false, false, false,
                0, 0, 0, List.of(), 2, List.of()), List.of(unavailable), interlocking);

        assertTrue(interlocking.get(section).occupied(),
                "off-route event cannot prove clearance while authoritative rail geometry is unavailable");
        assertFalse(interlocking.isAvailable(section));
        assertFalse(interlocking.reserve(Set.of(section), UUID.randomUUID()));
    }

    @Test
    void offRouteSnapshotReleasesTrackedOccupancy() {
        RailNodeId first = new RailNodeId(0, 0, 0);
        RailNodeId second = new RailNodeId(10, 0, 0);
        RailGraphEdge edge = new RailGraphEdge(RailEdgeId.of(first, second), first, second,
                false, false, false, List.of(first.center(), second.center()));
        BlockSectionId section = new BlockSectionId("railsec-offroute");
        var geometry = new RailGraphSectionOccupancyTracker.SectionGeometry(section, List.of(edge), true);
        GroundInterlocking interlocking = new GroundInterlocking();
        RailGraphSectionOccupancyTracker tracker = new RailGraphSectionOccupancyTracker();
        tracker.update(new VehicleSnapshot("minecraft:overworld", 3, true, false, true,
                4, 0.5, 0.5, List.of(), 1, List.of(new Vec3(4, 0.5, 0.5))),
                List.of(geometry), interlocking);
        assertTrue(interlocking.get(section).occupied());

        tracker.update(new VehicleSnapshot("minecraft:overworld", 3, false, false, false,
                0, 0, 0, List.of(), 2, List.of()), List.of(geometry), interlocking);

        assertFalse(interlocking.get(section).occupied());
    }
}
