package dev.nestaida.mtr4atc.common;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Ground-side section occupancy and route locking. Vehicle scripts never own this state. */
public final class GroundInterlocking {
    private final Map<BlockSectionId, GroundBlockSection> sections = new HashMap<>();
    private final Map<String, GroundRoute> routes = new HashMap<>();
    private final Map<String, UUID> activeRoutes = new HashMap<>();

    public synchronized void register(BlockSectionId id) {
        sections.putIfAbsent(id, new GroundBlockSection(id, BlockSectionState.CLEAR, null));
    }

    public synchronized void registerRoute(GroundRoute route) {
        if (routes.containsKey(route.id())) {
            throw new IllegalArgumentException("Route already registered: " + route.id());
        }
        if (route.conflictingRouteIds().contains(route.id())) {
            throw new IllegalArgumentException("A route cannot conflict with itself: " + route.id());
        }
        for (BlockSectionId sectionId : route.sections()) require(sectionId);
        routes.put(route.id(), route);
    }

    public synchronized void setOccupied(BlockSectionId id, boolean occupied) {
        GroundBlockSection current = require(id);
        if (current.state() == BlockSectionState.OUT_OF_SERVICE) return;
        if (occupied) {
            sections.put(id, new GroundBlockSection(id, current.state() == BlockSectionState.RESERVED ? BlockSectionState.RESERVED : BlockSectionState.OCCUPIED, current.reservationOwner(), true));
        } else if (current.occupied()) {
            sections.put(id, new GroundBlockSection(id, current.state() == BlockSectionState.RESERVED ? BlockSectionState.RESERVED : BlockSectionState.CLEAR, current.reservationOwner(), false));
        }
    }

    public synchronized boolean reserve(Collection<BlockSectionId> route, UUID vehicleInstanceId) {
        if (route.isEmpty()) return false;
        Set<BlockSectionId> unique = new HashSet<>(route);
        if (!canReserveSections(unique, vehicleInstanceId)) return false;
        for (BlockSectionId id : unique) {
            sections.put(id, new GroundBlockSection(id, BlockSectionState.RESERVED, vehicleInstanceId));
        }
        return true;
    }

    public synchronized boolean reserveRoute(String routeId, UUID vehicleInstanceId) {
        GroundRoute route = routes.get(routeId);
        if (route == null) throw new IllegalArgumentException("Unknown route: " + routeId);

        for (Map.Entry<String, UUID> active : activeRoutes.entrySet()) {
            GroundRoute activeRoute = routes.get(active.getKey());
            if (!active.getKey().equals(routeId) && conflicts(route, activeRoute)) {
                return false;
            }
        }
        if (!canReserveSections(route.sections(), vehicleInstanceId)) return false;

        for (BlockSectionId id : route.sections()) {
            sections.put(id, new GroundBlockSection(id, BlockSectionState.RESERVED, vehicleInstanceId));
        }
        activeRoutes.put(routeId, vehicleInstanceId);
        return true;
    }

    public synchronized void release(UUID vehicleInstanceId) {
        sections.replaceAll((id, section) ->
                section.state() == BlockSectionState.RESERVED && vehicleInstanceId.equals(section.reservationOwner())
                        ? new GroundBlockSection(id, section.occupied() ? BlockSectionState.OCCUPIED : BlockSectionState.CLEAR, null, section.occupied()) : section);
        activeRoutes.entrySet().removeIf(entry -> vehicleInstanceId.equals(entry.getValue()));
    }

    public synchronized GroundBlockSection get(BlockSectionId id) { return require(id); }

    /**
     * A section may only be taken out of service while clear. This prevents maintenance
     * state changes from silently erasing occupancy or an active reservation.
     */
    public synchronized void setOutOfService(BlockSectionId id, boolean disabled) {
        GroundBlockSection current = require(id);
        if (disabled) {
            if (current.occupied() || current.state() == BlockSectionState.RESERVED) {
                throw new IllegalStateException("Cannot disable occupied or reserved section: " + id.value());
            }
            sections.put(id, new GroundBlockSection(id, BlockSectionState.OUT_OF_SERVICE, null));
        } else if (current.state() == BlockSectionState.OUT_OF_SERVICE) {
            sections.put(id, new GroundBlockSection(id, BlockSectionState.CLEAR, null));
        }
    }

    private boolean canReserveSections(Collection<BlockSectionId> ids, UUID owner) {
        for (BlockSectionId id : ids) {
            GroundBlockSection section = require(id);
            if (section.state() == BlockSectionState.OUT_OF_SERVICE || section.occupied()) return false;
            if (section.state() == BlockSectionState.RESERVED && !owner.equals(section.reservationOwner())) return false;
        }
        return true;
    }

    private boolean conflicts(GroundRoute left, GroundRoute right) {
        return left.conflictingRouteIds().contains(right.id()) || right.conflictingRouteIds().contains(left.id());
    }

    private GroundBlockSection require(BlockSectionId id) {
        GroundBlockSection section = sections.get(id);
        if (section == null) throw new IllegalArgumentException("Unknown block section: " + id.value());
        return section;
    }
}
