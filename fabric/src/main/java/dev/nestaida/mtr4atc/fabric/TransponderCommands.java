package dev.nestaida.mtr4atc.fabric;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.nestaida.mtr4atc.common.DistanceSignalBand;
import dev.nestaida.mtr4atc.common.DynamicSignalProfile;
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
        root.then(CommandManager.literal("reload").executes(context -> {
            VehicleScriptRuntime.load();
            ScriptPackTransferNetworking.reloadApprovals();
            context.getSource().sendFeedback(
                    () -> Text.literal("MTR4-ATC server-side vehicle profiles reloaded"), false);
            return 1;
        }));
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
            terminal.configureDynamic(terminal.getTransponderId(),
                    new DynamicSignalProfile(bands, clearValue, unknownValue));
            return;
        }
        throw new IllegalArgumentException("Mode must be static or dynamic");
    }
}
