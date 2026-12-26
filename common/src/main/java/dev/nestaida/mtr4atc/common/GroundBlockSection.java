package dev.nestaida.mtr4atc.common;

import java.util.Objects;
import java.util.UUID;

/** Ground-owned section state. Vehicle scripts never own or mutate this state. */
public record GroundBlockSection(BlockSectionId id, BlockSectionState state, UUID reservationOwner) {
    public GroundBlockSection {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(state, "state");
        if (state == BlockSectionState.RESERVED && reservationOwner == null) {
            throw new IllegalArgumentException("Reserved section requires an owner");
        }
        if (state != BlockSectionState.RESERVED && reservationOwner != null) {
            throw new IllegalArgumentException("Only reserved sections may have an owner");
        }
    }
}
