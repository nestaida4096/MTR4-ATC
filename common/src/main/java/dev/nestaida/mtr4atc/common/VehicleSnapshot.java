package dev.nestaida.mtr4atc.common;
import java.util.List;
/** Immutable vehicle state copied from TSC; contains no mutable TSC objects. */
public record VehicleSnapshot(String dimension,long consistId,boolean onRoute,boolean reversed,boolean moving,
 double headX,double headY,double headZ,List<String> carVehicleIds,long capturedAtNanos,List<Vec3> footprintPoints) {
 public VehicleSnapshot {
  if(dimension==null||dimension.isBlank()) throw new IllegalArgumentException("dimension must not be blank");
  carVehicleIds=List.copyOf(carVehicleIds); footprintPoints=List.copyOf(footprintPoints);
 }
 public VehicleSnapshot(String dimension,long consistId,boolean onRoute,boolean reversed,boolean moving,
 double headX,double headY,double headZ,List<String> carVehicleIds,long capturedAtNanos) {
  this(dimension,consistId,onRoute,reversed,moving,headX,headY,headZ,carVehicleIds,capturedAtNanos,List.of());
 }
 public String key(){return dimension+"#"+consistId;}
}
