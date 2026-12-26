package dev.nestaida.mtr4atc.fabric;
import com.google.gson.*;
import dev.nestaida.mtr4atc.common.*;
import dev.nestaida.mtr4atc.fabric.mixin.VehicleExtraDataInvoker;
import net.fabricmc.loader.api.FabricLoader;
import org.mtr.core.data.Vehicle;
import java.io.*; import java.nio.file.*; import java.util.*; import java.util.concurrent.atomic.LongAdder;
public final class VehicleScriptRuntime {
 private static final Gson GSON=new Gson(); private static final int MAX_BYTES=65536;
 private static final Map<String,VehicleSignalScript> SCRIPTS=new HashMap<>();
 private static final LongAdder EXECUTED=new LongAdder(),MISSING=new LongAdder(),FAILURES=new LongAdder();
 private VehicleScriptRuntime(){}
 public static synchronized void load(){
  SCRIPTS.clear(); Path root=FabricLoader.getInstance().getConfigDir().resolve("mtr4-atc"), manifest=root.resolve("vehicles.json"), dir=root.resolve("scripts");
  try { Files.createDirectories(dir); if(!Files.exists(manifest)){Files.writeString(manifest,"{\n  \"apiVersion\": 1,\n  \"vehicles\": {}\n}\n"); return;}
   if(Files.size(manifest)>MAX_BYTES)throw new IOException("Manifest exceeds 64 KiB"); Manifest m; try(Reader r=Files.newBufferedReader(manifest)){m=GSON.fromJson(r,Manifest.class);}
   if(m==null||m.apiVersion!=1||m.vehicles==null||m.vehicles.size()>256)throw new IOException("Invalid API v1 manifest");
   for(var e:m.vehicles.entrySet()){if(e.getKey().isBlank()||e.getValue()==null||e.getValue().isBlank())throw new IOException("Blank vehicle ID or path");
    Path file=dir.resolve(e.getValue()).normalize(); if(!file.startsWith(dir.normalize()))throw new IOException("Script path escapes scripts directory"); if(Files.size(file)>MAX_BYTES)throw new IOException("Profile exceeds 64 KiB");
    Script f; try(Reader r=Files.newBufferedReader(file)){f=GSON.fromJson(r,Script.class);} if(f==null||f.apiVersion!=1||f.signals==null||f.signals.isEmpty()||f.signals.size()>256)throw new IOException("Invalid profile: "+file.getFileName());
    Map<Integer,VehicleControlAction> actions=new HashMap<>(); for(var signal:f.signals.entrySet()){if(signal.getValue()==null)throw new IOException("Missing action"); Action a=signal.getValue(); actions.put(Integer.parseInt(signal.getKey()),new VehicleControlAction(a.powerLevel,a.speedTarget));}
    SCRIPTS.put(e.getKey(),new VehicleSignalScript(1,actions)); }
   Mtr4AtcFabric.LOGGER.info("Loaded {} vehicle signal profiles",SCRIPTS.size());
  } catch(Exception e){SCRIPTS.clear();FAILURES.increment();Mtr4AtcFabric.LOGGER.error("Vehicle script load failed; scripts disabled",e);}
 }
 public static boolean execute(Vehicle vehicle,String vehicleId,int signal){VehicleSignalScript s; synchronized(VehicleScriptRuntime.class){s=SCRIPTS.get(vehicleId);} if(s==null){MISSING.increment();return false;} VehicleControlAction a=s.actionFor(signal); if(a==null){MISSING.increment();return false;}
  try{VehicleExtraDataInvoker inv=(VehicleExtraDataInvoker)vehicle.vehicleExtraData; if(a.powerLevel()!=null){int max=Math.max(0,Vehicle.MAX_POWER_LEVEL); inv.mtr4atc$setPowerLevel(Math.max(-max,Math.min(max,a.powerLevel())));} if(a.speedTarget()!=null)inv.mtr4atc$setSpeedTarget(a.speedTarget()); EXECUTED.increment();return true;}
  catch(RuntimeException e){FAILURES.increment();Mtr4AtcFabric.LOGGER.error("Vehicle script action failed: vehicleId={} consistId={} signal={}",vehicleId,vehicle.getId(),signal,e);return false;}
 }
 public static long executedCount(){return EXECUTED.sum();} public static long missingCount(){return MISSING.sum();} public static long failureCount(){return FAILURES.sum();}
 private static final class Manifest{int apiVersion;Map<String,String> vehicles;} private static final class Script{int apiVersion;Map<String,Action> signals;} private static final class Action{Integer powerLevel;Double speedTarget;}
}
