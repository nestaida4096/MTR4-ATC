package dev.nestaida.mtr4atc.common;
import java.util.Map;
/** Immutable exact-integer lookup table for a vehicle script profile. */
public record VehicleSignalScript(int apiVersion,Map<Integer,VehicleControlAction> signals) {
 public VehicleSignalScript {
  if(apiVersion!=1) throw new IllegalArgumentException("Unsupported script API version");
  if(signals==null||signals.isEmpty()||signals.size()>256) throw new IllegalArgumentException("Script must define 1..256 signals");
  signals=Map.copyOf(signals);
 }
 public VehicleControlAction actionFor(int value){return signals.get(value);}
}
