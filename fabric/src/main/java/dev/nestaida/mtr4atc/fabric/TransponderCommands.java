package dev.nestaida.mtr4atc.fabric;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.nestaida.mtr4atc.common.DistanceSignalBand;
import dev.nestaida.mtr4atc.common.DynamicSignalProfile;
import dev.nestaida.mtr4atc.common.DynamicBlockSignalBand;
import dev.nestaida.mtr4atc.common.DynamicBlockSignalProfile;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;

/** Operator diagnostics and manual transponder terminal configuration. */
public final class TransponderCommands {
    private TransponderCommands() {}

    public static void register(CommandDispatcher<ServerCommandSource> dispatcher) {
        LiteralArgumentBuilder<ServerCommandSource> root = CommandManager.literal("mtr4atc")
                .requires(source -> source.hasPermissionLevel(2));
        root.then(CommandManager.literal("status").executes(context -> {
            sourceStatus(context.getSource());
            return 1;
        }));
        root.then(CommandManager.literal("reload").executes(context -> {
            VehicleScriptRuntime.load();
            ScriptPackTransferNetworking.reloadApprovals();
            context.getSource().sendFeedback(
                    () -> Text.literal("MTR4-ATC server-side vehicle profiles reloaded"), false);
            return 1;
        }));
        root.then(CommandManager.literal("vehicles")
                .executes(context -> listNearbyVehicles(context.getSource(), 128))
                .then(CommandManager.argument("radius", IntegerArgumentType.integer(1, 512))
                        .executes(context -> listNearbyVehicles(context.getSource(),
                                IntegerArgumentType.getInteger(context, "radius")))));
        root.then(CommandManager.literal("terminal")
                .then(CommandManager.argument("x", IntegerArgumentType.integer())
                .then(CommandManager.argument("y", IntegerArgumentType.integer())
                .then(CommandManager.argument("z", IntegerArgumentType.integer())
                .then(CommandManager.argument("mode", StringArgumentType.word())
                .then(CommandManager.argument("settings", StringArgumentType.greedyString())
                .executes(context -> configureTerminal(
                        context.getSource(),
                        new BlockPos(IntegerArgumentType.getInteger(context, "x"),
                                IntegerArgumentType.getInteger(context, "y"),
                                IntegerArgumentType.getInteger(context, "z")),
                        StringArgumentType.getString(context, "mode"),
                        StringArgumentType.getString(context, "settings")))))))));
        root.then(CommandManager.literal("scriptpack")
                .then(CommandManager.literal("approve")
                        .then(CommandManager.argument("packId", StringArgumentType.string())
                        .then(CommandManager.argument("manifestSha256", StringArgumentType.word())
                        .executes(context -> {
                            boolean added = ScriptPackTransferNetworking.approve(
                                    StringArgumentType.getString(context, "packId"),
                                    StringArgumentType.getString(context, "manifestSha256"));
                            context.getSource().sendFeedback(() -> Text.literal(added ? "Script pack approval added" : "Script pack already approved"), false);
                            return 1;
                        }))))
                .then(CommandManager.literal("revoke")
                        .then(CommandManager.argument("packId", StringArgumentType.string())
                        .then(CommandManager.argument("manifestSha256", StringArgumentType.word())
                        .executes(context -> {
                            boolean removed = ScriptPackTransferNetworking.revoke(
                                    StringArgumentType.getString(context, "packId"),
                                    StringArgumentType.getString(context, "manifestSha256"));
                            context.getSource().sendFeedback(() -> Text.literal(removed ? "Script pack approval revoked" : "Approval not found"), false);
                            return removed ? 1 : 0;
                        })))));
        dispatcher.register(root);
    }

    private static void sourceStatus(ServerCommandSource source) {
        source.sendFeedback(() -> Text.literal(String.format(java.util.Locale.ROOT,
                "ATC runtime: profiles=%d executed=%d missing=%d failures=%d activeCaps=%d clampedTicks=%d",
                VehicleScriptRuntime.profileCount(), VehicleScriptRuntime.executedCount(),
                VehicleScriptRuntime.missingCount(), VehicleScriptRuntime.failureCount(),
                VehicleScriptRuntime.activeSpeedLimitCount(), VehicleScriptRuntime.clampedTickCount())), false);
        source.sendFeedback(() -> Text.literal("Last action: " + VehicleScriptRuntime.lastActionSummary()), false);
        source.sendFeedback(() -> Text.literal("Tracked vehicles="
                + dev.nestaida.mtr4atc.fabric.tsc.VehicleCommandDispatcher.trackedTargets()
                + " pendingCommands=" + dev.nestaida.mtr4atc.fabric.tsc.VehicleCommandDispatcher.pendingCommands()), false);
    }

    private static int listNearbyVehicles(ServerCommandSource source, int radius) {
        var origin = source.getPosition();
        // MTR/TSC uses "namespace/path" (e.g. "minecraft/overworld"),
        // while Minecraft Identifier#toString() uses "namespace:path".
        // Match the exact dimension key stored in Simulator.dimension.
        var worldId = source.getWorld().getRegistryKey().getValue();
        String mtrDimension = worldId.getNamespace() + "/" + worldId.getPath();
        var nearby = dev.nestaida.mtr4atc.fabric.tsc.VehicleCommandDispatcher.nearbyVehicles(
                mtrDimension, origin.x, origin.y, origin.z, radius);
        source.sendFeedback(() -> Text.literal(
                "Nearby MTR vehicles: " + nearby.size() + " (radius=" + radius + " blocks)"), false);
        if (nearby.isEmpty()) {
            source.sendFeedback(() -> Text.literal(
                    "No recently tracked on-route vehicles found. Vehicle telemetry refreshes during TSC simulation."), false);
            return 1;
        }
        for (var entry : nearby) {
            var snapshot = entry.snapshot();
            double distance = Math.sqrt(entry.distanceSquared());
            source.sendFeedback(() -> Text.literal(String.format(
                    java.util.Locale.ROOT,
                    "Consist ID=%d distance=%.1fm head=(%.1f, %.1f, %.1f) reversed=%s moving=%s cars=%d",
                    snapshot.consistId(), distance, snapshot.headX(), snapshot.headY(), snapshot.headZ(),
                    snapshot.reversed(), snapshot.moving(), snapshot.carVehicleIds().size())), false);
            Double atcCap = dev.nestaida.mtr4atc.fabric.tsc.VehicleCommandDispatcher.speedLimitKmh(
                    mtrDimension, snapshot.consistId());
            source.sendFeedback(() -> Text.literal(atcCap == null
                    ? "  ATC speed cap=NONE"
                    : String.format(java.util.Locale.ROOT, "  ATC speed cap=%.3f km/h", atcCap)), false);
            for (int i = 0; i < snapshot.carVehicleIds().size(); i++) {
                String vehicleId = snapshot.carVehicleIds().get(i);
                boolean matched = VehicleScriptRuntime.hasProfile(vehicleId);
                int carNumber = i + 1;
                source.sendFeedback(() -> Text.literal(String.format(
                        java.util.Locale.ROOT, "  Car %d: resource-pack vehicle ID=%s profile=%s",
                        carNumber, vehicleId, matched ? "MATCHED" : "NOT_FOUND")), false);
            }
        }
        return nearby.size();
    }

    private static int configureTerminal(ServerCommandSource source, BlockPos pos,
                                          String mode, String settings) {
        if (source.getWorld().getBlockState(pos.up()).isAir()) {
            source.sendError(Text.literal("A transponder terminal must be directly beneath a rail/block."));
            return 0;
        }
        if (!(source.getWorld().getBlockEntity(pos) instanceof TransponderBlockEntity terminal)) {
            source.sendError(Text.literal("No MTR4-ATC transponder terminal exists at " + pos.toShortString()));
            return 0;
        }
        try {
            applySettings(terminal, mode, settings);
            source.sendFeedback(() -> Text.literal("Transponder configured: " + mode), false);
            return 1;
        } catch (RuntimeException exception) {
            source.sendError(Text.literal("Terminal configuration rejected: " + exception.getMessage()));
            return 0;
        }
    }

    public static void applySettings(TransponderBlockEntity terminal, String mode, String settings) {
        if ("static".equalsIgnoreCase(mode)) {
            terminal.configureStatic(terminal.getTransponderId(), Integer.parseInt(settings.trim()));
            return;
        }
        if ("dynamic".equalsIgnoreCase(mode)) {
            String[] parts = settings.trim().split("\\s+", 3);
            if (parts.length != 3) throw new IllegalArgumentException(
                    "Expected <clearValue> <unknownSafeValue> <maxDistance:value,...>");
            int clearValue = Integer.parseInt(parts[0]);
            int unknownValue = Integer.parseInt(parts[1]);
            String[] encodedBands = parts[2].split(",");
            if (encodedBands.length < 1 || encodedBands.length > 32)
                throw new IllegalArgumentException("Dynamic profiles require 1..32 distance bands");
            List<DistanceSignalBand> bands = new ArrayList<>();
            for (String encoded : encodedBands) {
                String[] pair = encoded.trim().split(":", 2);
                if (pair.length != 2) throw new IllegalArgumentException("Each band must be maxDistance:value");
                bands.add(new DistanceSignalBand(Double.parseDouble(pair[0]), Integer.parseInt(pair[1])));
            }
            terminal.configureDynamic(terminal.getTransponderId(), new DynamicSignalProfile(bands, clearValue, unknownValue));
            return;
        }
        if ("dynamic-blocks".equalsIgnoreCase(mode) || "dynamic_blocks".equalsIgnoreCase(mode)) {
            String[] parts = settings.trim().split("\\s+", 3);
            if (parts.length != 3) throw new IllegalArgumentException(
                    "Expected <clearValue> <unknownSafeValue> <maximumBlockCount:value,...>");
            int clearValue = Integer.parseInt(parts[0]);
            int unknownValue = Integer.parseInt(parts[1]);
            String[] encodedBands = parts[2].split(",");
            if (encodedBands.length < 1 || encodedBands.length > 32)
                throw new IllegalArgumentException("Block profiles require 1..32 bands");
            List<DynamicBlockSignalBand> bands = new ArrayList<>();
            for (String encoded : encodedBands) {
                String[] pair = encoded.trim().split(":", 2);
                if (pair.length != 2) throw new IllegalArgumentException("Each band must be maximumBlockCount:value");
                bands.add(new DynamicBlockSignalBand(Integer.parseInt(pair[0]), Integer.parseInt(pair[1])));
            }
            terminal.configureDynamicBlocks(terminal.getTransponderId(),
                    new DynamicBlockSignalProfile(bands, clearValue, unknownValue));
            return;
        }
        throw new IllegalArgumentException("Mode must be static, dynamic or dynamic-blocks");
    }
}
