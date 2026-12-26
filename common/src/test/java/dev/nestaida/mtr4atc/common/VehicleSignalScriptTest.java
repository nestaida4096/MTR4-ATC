package dev.nestaida.mtr4atc.common;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
class VehicleSignalScriptTest {
 @Test void exactSignedIntegerLookup(){VehicleControlAction stop=new VehicleControlAction(0,0.0); VehicleSignalScript s=new VehicleSignalScript(1,Map.of(Integer.MIN_VALUE,stop)); assertSame(stop,s.actionFor(Integer.MIN_VALUE)); assertNull(s.actionFor(Integer.MAX_VALUE));}
 @Test void rejectsInvalidScriptAndControl(){assertThrows(IllegalArgumentException.class,()->new VehicleSignalScript(2,Map.of(0,new VehicleControlAction(0,null)))); assertThrows(IllegalArgumentException.class,()->new VehicleSignalScript(1,Map.of())); assertThrows(IllegalArgumentException.class,()->new VehicleControlAction(null,Double.NaN)); assertThrows(IllegalArgumentException.class,()->new VehicleControlAction(null,-1.0));}
}
