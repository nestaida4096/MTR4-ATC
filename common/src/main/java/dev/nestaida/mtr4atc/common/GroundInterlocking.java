package dev.nestaida.mtr4atc.common;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Minimal ground-side block reservation model; all methods are synchronized. */
public final class GroundInterlocking {
    private final Map<BlockSectionId, GroundBlockSection> sections = new HashMap<>();
    private final Map<String, Set<BlockSectionId>> conflictingRoutes = new HashMap<>();

    public synchronized void register(BlockSectionId id) {
        sections.putIfAbsent(id, new GroundBlockSection(id, BlockSectionState.CLEAR, null));
    }

    public synchronized void setOccupied(BlockSectionId id, boolean occupied) {
        GroundBlockSection current = require(id);
        if (current.state() == BlockSectionState.OUT_OF_SERVICE) return;
        if (current.state() == BlockSectionState.RESERVED && occupied) {
            sections.put(id, new GroundBlockSection(id, BlockSectionState.OCCUPIED, null));
        } else if (occupied) {
            sections.put(id, new GroundBlockSection(id, BlockSectionState.OCCUPIED, null));
        } else if (current.state() == BlockSectionState.OCCUPIED) {
            sections.put(id, new GroundBlockSection(id, BlockSectionState.CLEAR, null));
        }
    }

    public synchronized boolean reserve(Collection<BlockSectionId> route, UUID vehicleInstanceId) {
        if (route.isEmpty()) return false;
        Set<BlockSectionId> unique = new HashSet<>(route);
        for (BlockSectionId id : unique) {
            GroundBlockSection section = require(id);
            if (section.state() == BlockSectionState.OUT_OF_SERVICE || section.state() == BlockSectionState.OCCUPIED) return false;
            if (section.state() == BlockSectionState.RESERVED && !vehicleInstanceId.equals(section.reservationOwner())) return false;
        }
        for (BlockSectionId id : unique) {
            sections.put(id, new GroundBlockSection(id, BlockSectionState.RESERVED, vehicleInstanceId));
        }
        return true;
    }

    public synchronized void release(UUID vehicleInstanceId) {
        sections.replaceAll((id, section) -> section.state() == BlockSectionState.RESERVED && vehicleInstanceId.equals(section.reservationOwner())
                ? new GroundBlockSection(id, BlockSectionState.CLEAR, null) : section);
    }

    public synchronized GroundBlockSection get(BlockSectionId id) { return require(id); }

    public synchronized void setOutOfService(BlockSectionId id, boolean disabled) {
        GroundBlockSection current = require(id);
        sections.put(id, disabled
                ? new GroundBlockSection(id, BlockSectionState.OUT_OF_SERVICE, null)
                : new GroundBlockSection(id, BlockSectionState.CLEAR, null));
    }

    private GroundBlockSection require(BlockSectionId id) {
        GroundBlockSection section = sections.get(id);
        if (section == null) throw new IllegalArgumentException("Unknown block section: " + id.value());
        return section;
    }
}
