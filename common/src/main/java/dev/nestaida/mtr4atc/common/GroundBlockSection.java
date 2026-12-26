package dev.nestaida.mtr4atc.common;
import java.util.Objects;
import java.util.UUID;
/** Ground-owned section state; occupancy and reservation are tracked independently. */
public record GroundBlockSection(BlockSectionId id, BlockSectionState state, UUID reservationOwner, boolean occupied) {
 public GroundBlockSection {
  Objects.requireNonNull(id,"id"); Objects.requireNonNull(state,"state");
  if(state==BlockSectionState.RESERVED&&reservationOwner==null) throw new IllegalArgumentException("Reserved section requires an owner");
  if(state!=BlockSectionState.RESERVED&&reservationOwner!=null) throw new IllegalArgumentException("Only reserved sections may have an owner");
  if(state==BlockSectionState.OCCUPIED&&!occupied) throw new IllegalArgumentException("Occupied state requires occupancy");
  if(state==BlockSectionState.CLEAR&&occupied) throw new IllegalArgumentException("Clear state cannot be occupied");
  if(state==BlockSectionState.OUT_OF_SERVICE&&occupied) throw new IllegalArgumentException("Out-of-service state cannot be occupied");
 }
 public GroundBlockSection(BlockSectionId id,BlockSectionState state,UUID owner){this(id,state,owner,state==BlockSectionState.OCCUPIED);}
}
