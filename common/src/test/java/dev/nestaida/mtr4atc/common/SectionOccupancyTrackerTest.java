package dev.nestaida.mtr4atc.common;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
class SectionOccupancyTrackerTest {
 private SectionVolume volume(){return new SectionVolume("minecraft:overworld",new BlockSectionId("A"),0,0,0,10,2,2);}
 private VehicleSnapshot snapshot(long id,boolean route,Vec3... points){return new VehicleSnapshot("minecraft:overworld",id,route,false,true,0,1,1,List.of("test:car"),10,List.of(points));}
 @Test void sectionRemainsOccupiedUntilLastBogieLeaves(){
  GroundInterlocking i=new GroundInterlocking(); BlockSectionId id=new BlockSectionId("A"); i.register(id); SectionOccupancyTracker t=new SectionOccupancyTracker();
  t.update(snapshot(1,true,new Vec3(1,1,1),new Vec3(12,1,1)),List.of(volume()),i); assertEquals(BlockSectionState.OCCUPIED,i.get(id).state());
  t.update(snapshot(1,true,new Vec3(12,1,1),new Vec3(13,1,1)),List.of(volume()),i); assertEquals(BlockSectionState.CLEAR,i.get(id).state());
 }
 @Test void multipleConsistsKeepSectionOccupied(){
  GroundInterlocking i=new GroundInterlocking(); BlockSectionId id=new BlockSectionId("A"); i.register(id); SectionOccupancyTracker t=new SectionOccupancyTracker();
  t.update(snapshot(1,true,new Vec3(1,1,1)),List.of(volume()),i); t.update(snapshot(2,true,new Vec3(2,1,1)),List.of(volume()),i);
  t.update(snapshot(1,false),List.of(volume()),i); assertEquals(BlockSectionState.OCCUPIED,i.get(id).state());
  t.update(snapshot(2,false),List.of(volume()),i); assertEquals(BlockSectionState.CLEAR,i.get(id).state());
 }
 @Test void multipleMarkersWithSameSectionIdAreCombined(){
  GroundInterlocking i=new GroundInterlocking(); BlockSectionId id=new BlockSectionId("A"); i.register(id); SectionOccupancyTracker t=new SectionOccupancyTracker();
  SectionVolume first=volume(); SectionVolume second=new SectionVolume("minecraft:overworld",id,20,0,0,30,2,2);
  t.update(snapshot(1,true,new Vec3(2,1,1),new Vec3(25,1,1)),List.of(first,second),i);
  assertEquals(BlockSectionState.OCCUPIED,i.get(id).state());
  t.update(snapshot(1,true,new Vec3(25,1,1)),List.of(first,second),i);
  assertEquals(BlockSectionState.OCCUPIED,i.get(id).state());
  t.update(snapshot(1,true,new Vec3(40,1,1)),List.of(first,second),i);
  assertEquals(BlockSectionState.CLEAR,i.get(id).state());
 }
 @Test void unloadedVolumeDoesNotClearPotentialOccupancy(){
  GroundInterlocking i=new GroundInterlocking(); BlockSectionId id=new BlockSectionId("A"); i.register(id); SectionOccupancyTracker t=new SectionOccupancyTracker();
  t.update(snapshot(1,true,new Vec3(1,1,1)),List.of(volume()),i); t.update(snapshot(1,true,new Vec3(20,1,1)),List.of(),i);
  assertEquals(BlockSectionState.OCCUPIED,i.get(id).state());
 }
}
