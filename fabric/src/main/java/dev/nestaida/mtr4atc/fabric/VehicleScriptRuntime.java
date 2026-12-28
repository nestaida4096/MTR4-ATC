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
import java.util.concurrent.atomic.LongAdder;

/** Server-owned vehicle response profiles, persistent ATC speed caps and stop recovery. */
public final class VehicleScriptRuntime {
    private static final Gson GSON = new Gson();
    private static final int MAX_BYTES = 65536;
    private static final Map<String, VehicleSignalScript> SCRIPTS = new HashMap<>();
    // VehicleSchema is mutable; use identity semantics so a changing equals/hashCode cannot orphan a cap.
    private static final Map<Vehicle, Double> SPEED_LIMITS =
            Collections.synchronizedMap(new IdentityHashMap<>());
    // A zero-speed signal is latched until automatic stop recovery or an explicit manual reset.
    private static final Set<Vehicle> ATC_STOP_LATCHES =
            Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
    private static final LongAdder EXECUTED = new LongAdder(), MISSING = new LongAdder(), FAILURES = new LongAdder();
    private static final LongAdder CLAMPED_TICKS = new LongAdder();
    private static final LongAdder AUTO_STOP_RECOVERIES = new LongAdder(), MANUAL_STOP_RECOVERIES = new LongAdder();
    private static volatile String lastActionVehicleId = "none";
    private static volatile long lastActionConsistId;
    private static volatile int lastActionSignal;
    private static volatile Double lastActionSpeedTargetKmh;

    private VehicleScriptRuntime() {}

    public static synchronized void load() {
        SCRIPTS.clear();
        SPEED_LIMITS.clear();
        ATC_STOP_LATCHES.clear();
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
            if (speedLimit == null) {
                SPEED_LIMITS.remove(vehicle);
                ATC_STOP_LATCHES.remove(vehicle);
            } else {
                SPEED_LIMITS.put(vehicle, speedLimit);
                if (speedLimit == 0) ATC_STOP_LATCHES.add(vehicle);
                else ATC_STOP_LATCHES.remove(vehicle);
            }
            lastActionVehicleId = vehicleId;
            lastActionConsistId = vehicle.getId();
            lastActionSignal = signal;
            lastActionSpeedTargetKmh = action.speedTarget();
            EXECUTED.increment();
            return true;
        } catch (RuntimeException exception) {
            FAILURES.increment();
            Mtr4AtcFabric.LOGGER.error("Vehicle script action failed: vehicleId={} consistId={} signal={}",
                    vehicleId, vehicle.getId(), signal, exception);
            return false;
        }
    }

    /** True while a zero-speed ATC action is awaiting the appropriate recovery operation. */
    public static boolean isStopLatched(Vehicle vehicle) {
        return ATC_STOP_LATCHES.contains(vehicle);
    }

    /** Called only from MTR's stopped simulation branch; automatic operation recovers at standstill. */
    public static boolean recoverAutomaticStop(Vehicle vehicle) {
        if (!ATC_STOP_LATCHES.remove(vehicle)) return false;
        SPEED_LIMITS.remove(vehicle);
        AUTO_STOP_RECOVERIES.increment();
        Mtr4AtcFabric.LOGGER.info("ATC automatic stop recovery: consistId={}", vehicle.getId());
        return true;
    }

    /** Called on the owning Simulator thread after validating the requesting player is the driver. */
    public static boolean recoverManualStop(Vehicle vehicle) {
        if (!vehicle.vehicleExtraData.getIsCurrentlyManual() || !ATC_STOP_LATCHES.remove(vehicle)) return false;
        SPEED_LIMITS.remove(vehicle);
        // Require a fresh manual power input after acknowledgement; never reuse a stale traction notch.
        ((VehicleExtraDataInvoker) vehicle.vehicleExtraData).mtr4atc$setPowerLevel(0);
        MANUAL_STOP_RECOVERIES.increment();
        Mtr4AtcFabric.LOGGER.info("ATC manual stop recovery: consistId={}", vehicle.getId());
        return true;
    }

    /** Called from Vehicle.simulate's tail on the same TSC simulation thread. */
    public static Double speedLimitMetersPerMillisecond(Vehicle vehicle) {
        return SPEED_LIMITS.get(vehicle);
    }

    public static void clearVehicle(Vehicle vehicle) {
        if (vehicle != null) {
            SPEED_LIMITS.remove(vehicle);
            ATC_STOP_LATCHES.remove(vehicle);
        }
    }

    public static void clearAll() {
        SPEED_LIMITS.clear();
        ATC_STOP_LATCHES.clear();
    }

    public static double speedLimitKmh(Vehicle vehicle) {
        Double limit = SPEED_LIMITS.get(vehicle);
        return limit == null ? Double.NaN : limit * 3_600.0;
    }

    public static int activeSpeedLimitCount() {
        synchronized (SPEED_LIMITS) { return SPEED_LIMITS.size(); }
    }

    public static long autoStopRecoveryCount() { return AUTO_STOP_RECOVERIES.sum(); }
    public static long manualStopRecoveryCount() { return MANUAL_STOP_RECOVERIES.sum(); }
    public static void recordClampedTick() { CLAMPED_TICKS.increment(); }
    public static long clampedTickCount() { return CLAMPED_TICKS.sum(); }
    public static long executedCount() { return EXECUTED.sum(); }
    public static long missingCount() { return MISSING.sum(); }
    public static long failureCount() { return FAILURES.sum(); }
    public static int profileCount() { synchronized (VehicleScriptRuntime.class) { return SCRIPTS.size(); } }
    public static String lastActionSummary() {
        Double target = lastActionSpeedTargetKmh;
        return target == null ? String.format(java.util.Locale.ROOT,
                "vehicle=%s consist=%d signal=%d speedTarget=unset", lastActionVehicleId, lastActionConsistId, lastActionSignal)
                : String.format(java.util.Locale.ROOT,
                "vehicle=%s consist=%d signal=%d speedTarget=%.3fkm/h", lastActionVehicleId, lastActionConsistId, lastActionSignal, target);
    }

    private static final class Manifest { int apiVersion; Map<String, String> vehicles; }
    private static final class Script { int apiVersion; Map<String, Action> signals; }
    private static final class Action { Integer powerLevel; Double speedTarget; }
}
