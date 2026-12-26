package dev.nestaida.mtr4atc.common;
import java.util.Objects;
/** Derives a wayside aspect exclusively from ground-owned section and route state. */
public final class GroundSignalController {
 private final GroundInterlocking interlocking; private final SignalOutputTable outputs;
 public GroundSignalController(GroundInterlocking interlocking,SignalOutputTable outputs){this.interlocking=Objects.requireNonNull(interlocking);this.outputs=Objects.requireNonNull(outputs);}
 public SignalValue output(BlockSectionId protectedSection,BlockSectionId nextSection,boolean enabled,boolean routeAvailable){
  GroundBlockSection protectedState=interlocking.get(protectedSection);
  if(!enabled||!routeAvailable||!interlocking.isAvailable(protectedSection)||protectedState.occupied()||protectedState.state()==BlockSectionState.OUT_OF_SERVICE)return outputs.select(SignalAspect.STOP,enabled,protectedState);
  if(nextSection!=null){GroundBlockSection next=interlocking.get(nextSection);if(!interlocking.isAvailable(nextSection)||next.state()==BlockSectionState.OUT_OF_SERVICE)return outputs.select(SignalAspect.STOP,true,protectedState);if(next.occupied()||next.state()==BlockSectionState.RESERVED)return outputs.select(SignalAspect.CAUTION,true,protectedState);}
  return outputs.select(SignalAspect.PROCEED,true,protectedState);
 }
}