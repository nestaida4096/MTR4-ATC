package dev.nestaida.mtr4atc.common;
import java.util.*;
/**
 * Occupancy is derived from all bogie points. Unloaded volumes retain their last
 * state; loss of observation must not clear a potentially occupied section.
 */
public final class SectionOccupancyTracker {
 private final Map<String,Set<BlockSectionId>> byVehicle=new HashMap<>();
 public synchronized void update(VehicleSnapshot snapshot,List<SectionVolume> loaded,GroundInterlocking interlocking){
  String key=snapshot.key(); Set<BlockSectionId> previous=byVehicle.getOrDefault(key,Set.of());
  Set<BlockSectionId> next=new HashSet<>(previous); Set<BlockSectionId> loadedIds=new HashSet<>();
  for(SectionVolume v:loaded) if(v.dimension().equals(snapshot.dimension())) loadedIds.add(v.sectionId());
  if(!snapshot.onRoute()) byVehicle.remove(key);
  else {
   List<Vec3> points=snapshot.footprintPoints().isEmpty()?List.of(new Vec3(snapshot.headX(),snapshot.headY(),snapshot.headZ())):snapshot.footprintPoints();
   Set<BlockSectionId> occupiedHere=new HashSet<>();
   for(SectionVolume v:loaded) if(v.dimension().equals(snapshot.dimension())&&points.stream().anyMatch(v::contains)) occupiedHere.add(v.sectionId());
   next.removeAll(loadedIds); next.addAll(occupiedHere);
   if(next.isEmpty()) byVehicle.remove(key); else byVehicle.put(key,next);
  }
  Set<BlockSectionId> changed=new HashSet<>(previous); changed.addAll(next); changed.retainAll(loadedIds);
  for(BlockSectionId id:changed){
   boolean occupied=byVehicle.values().stream().anyMatch(ids->ids.contains(id));
   if(interlocking.get(id).state()!=BlockSectionState.OUT_OF_SERVICE) interlocking.setOccupied(id,occupied);
  }
 }
 public synchronized int trackedVehicles(){return byVehicle.size();}
 public synchronized void clear(){byVehicle.clear();}
}
