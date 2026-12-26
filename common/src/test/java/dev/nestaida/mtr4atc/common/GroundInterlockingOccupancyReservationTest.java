package dev.nestaida.mtr4atc.common;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
class GroundInterlockingOccupancyReservationTest {
 @Test void occupancyDoesNotEraseReservationAndReservationReleaseDoesNotClearOccupiedSection(){
  GroundInterlocking i=new GroundInterlocking(); BlockSectionId id=new BlockSectionId("X"); i.register(id); UUID owner=UUID.randomUUID();
  assertTrue(i.reserve(List.of(id),owner)); i.setOccupied(id,true);
  assertEquals(BlockSectionState.RESERVED,i.get(id).state()); assertTrue(i.get(id).occupied());
  assertFalse(i.reserve(List.of(id),UUID.randomUUID()));
  i.release(owner); assertEquals(BlockSectionState.OCCUPIED,i.get(id).state()); assertTrue(i.get(id).occupied());
  i.setOccupied(id,false); assertEquals(BlockSectionState.CLEAR,i.get(id).state());
 }
}
