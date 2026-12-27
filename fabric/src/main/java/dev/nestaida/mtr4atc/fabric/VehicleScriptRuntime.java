package dev.nestaida.mtr4atc.fabric;

import com.google.gson.*;
import dev.nestaida.mtr4atc.common.AtcSpeedLimit;
import dev.nestaida.mtr4atc.common.VehicleControlAction;
import dev.nestaida.mtr4atc.common.VehicleSignalScript;
import dev.nestaida.mtr4atc.fabric.mixin.VehicleExtraDataInvoker;
import net.fabricmc.loader.api.FabricLoader;
import org.mtr.core.data.Vehicle;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/** Server-owned vehicle response profiles and persistent ATC speed caps. */
public final class VehicleScriptRuntime {
    private static final Gson GSON = new Gson();
    private static final int MAX_BYTES = 65536;
    private static final Map<String, VehicleSignalScript> SCRIPTS = new HashMap<>();
    private static final ConcurrentHashMap<Vehicle, Double> SPEED_LIMITS = new ConcurrentHashMap<>();
    private static final LongAdder EXECUTED = new LongAdder(), MISSING = new LongAdder(), FAILURES = new LongAdder();

    private VehicleScriptRuntime() {}

    public static synchronized void load() {
        SCRIPTS.clear();
        SPEED_LIMITS.clear();
        Path root = FabricLoader.getInstance().getConfigDir().resolve("mtr4-atc");
        Path manifest = root.resolve("vehicles.json");
        Path dir = root.resolve("scripts");
        try {
            Files.createDirectories(dir);
            if (!Files.exists(manifest)) {
                Files.writeString(manifest, "{\n  \"apiVersion\": 1,\n  \"vehicles\": {}\n}\n");
                return;
            }
            if (Files.size(manifest) > MAX_BYTES) throw new IOException("Manifest exceeds 64 KiB");
            Manifest m;
            try (Reader reader = Files.newBufferedReader(manifest)) { m = GSON.fromJson(reader, Manifest.class); }
            if (m == null || m.apiVersion != 1 || m.vehicles == null || m.vehicles.size() > 256)
                throw new IOException("Invalid API v1 manifest");
            for (var entry : m.vehicles.entrySet()) {
                if (entry.getKey().isBlank() || entry.getValue() == null || entry.getValue().isBlank())
                    throw new IOException("Blank vehicle ID or path");
                Path file = dir.resolve(entry.getValue()).normalize();
                if (!file.startsWith(dir.normalize())) throw new IOException("Profile path escapes scripts directory");
                if (Files.size(file) > MAX_BYTES) throw new IOException("Profile exceeds 64 KiB");
                Script profile;
                try (Reader reader = Files.newBufferedReader(file)) { profile = GSON.fromJson(reader, Script.class); }
                if (profile == null || profile.apiVersion != 1 || profile.signals == null
                        || profile.signals.isEmpty() || profile.signals.size() > 256)
                    throw new IOException("Invalid profile: " + file.getFileName());
                Map<Integer, VehicleControlAction> actions = new HashMap<>();
                for (var signal : profile.signals.entrySet()) {
                    if (signal.getValue() == null) throw new IOException("Missing action");
                    Action action = signal.getValue();
                    actions.put(Integer.parseInt(signal.getKey()),
                            new VehicleControlAction(action.powerLevel, action.speedTarget));
                }
                SCRIPTS.put(entry.getKey(), new VehicleSignalScript(1, actions));
            }
            Mtr4AtcFabric.LOGGER.info("Loaded {} vehicle signal profiles", SCRIPTS.size());
        } catch (Exception exception) {
            SCRIPTS.clear();
            FAILURES.increment();
            Mtr4AtcFabric.LOGGER.error("Vehicle script load failed; scripts disabled", exception);
        }
    }

    public static synchronized boolean hasProfile(String vehicleId) {
        return SCRIPTS.containsKey(vehicleId);
    }

    /** Execute on the owning TSC simulator thread. A known action without speedTarget clears the ATC cap. */
    public static boolean execute(Vehicle vehicle, String vehicleId, int signal) {
        VehicleSignalScript script;
        synchronized (VehicleScriptRuntime.class) { script = SCRIPTS.get(vehicleId); }
        if (script == null) { MISSING.increment(); return false; }
        VehicleControlAction action = script.actionFor(signal);
        if (action == null) { MISSING.increment(); return false; }
        try {
            VehicleExtraDataInvoker invoker = (VehicleExtraDataInvoker) vehicle.vehicleExtraData;
            if (action.powerLevel() != null) {
                int max = Math.max(0, Vehicle.MAX_POWER_LEVEL);
                invoker.mtr4atc$setPowerLevel(Math.max(0, Math.min(max, action.powerLevel())));
            }
            Double speedLimit = AtcSpeedLimit.kmhToMetersPerMillisecondOrNull(action.speedTarget());
            if (speedLimit == null) SPEED_LIMITS.remove(vehicle);
            else SPEED_LIMITS.put(vehicle, speedLimit);
            EXECUTED.increment();
            return true;
        } catch (RuntimeException exception) {
            FAILURES.increment();
            Mtr4AtcFabric.LOGGER.error("Vehicle script action failed: vehicleId={} consistId={} signal={}",
                    vehicleId, vehicle.getId(), signal, exception);
            return false;
        }
    }

    /** Called from Vehicle.simulate's tail on the same TSC simulation thread. */
    public static Double speedLimitMetersPerMillisecond(Vehicle vehicle) {
        return SPEED_LIMITS.get(vehicle);
    }

    public static void clearVehicle(Vehicle vehicle) {
        if (vehicle != null) SPEED_LIMITS.remove(vehicle);
    }

    public static void clearAll() { SPEED_LIMITS.clear(); }

    public static long executedCount() { return EXECUTED.sum(); }
    public static long missingCount() { return MISSING.sum(); }
    public static long failureCount() { return FAILURES.sum(); }

    private static final class Manifest { int apiVersion; Map<String, String> vehicles; }
    private static final class Script { int apiVersion; Map<String, Action> signals; }
    private static final class Action { Integer powerLevel; Double speedTarget; }
}
