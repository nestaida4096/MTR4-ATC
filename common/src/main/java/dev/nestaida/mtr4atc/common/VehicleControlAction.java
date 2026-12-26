package dev.nestaida.mtr4atc.common;
/** Bounded declarative vehicle response to one received integer. */
public record VehicleControlAction(Integer powerLevel,Double speedTarget) {
 public VehicleControlAction {
  if(powerLevel==null&&speedTarget==null) throw new IllegalArgumentException("At least one control is required");
  if(powerLevel!=null&&powerLevel<0) throw new IllegalArgumentException("powerLevel must be non-negative");
  if(speedTarget!=null&&(!Double.isFinite(speedTarget)||speedTarget<0)) throw new IllegalArgumentException("speedTarget must be finite and non-negative");
 }
}
