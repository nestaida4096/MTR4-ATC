package dev.nestaida.mtr4atc.fabric;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.nestaida.mtr4atc.common.DistanceSignalBand;
import dev.nestaida.mtr4atc.common.DynamicSignalProfile;
import net.minecraft.block.BlockState;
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
        dispatcher.register(CommandManager.literal("mtr4atc")
                .requires(source -> source.hasPermissionLevel(2))
                .then(CommandManager.literal("reload").executes(context -> {
                    VehicleScriptRuntime.load();
                    context.getSource().sendFeedback(
                            () -> Text.literal("MTR4-ATC server-side vehicle profiles reloaded"), false);
                    return 1;
                }))
                .then(CommandManager.literal("terminal")
                        .then(CommandManager.argument("x", IntegerArgumentType.integer())
                                .then(CommandManager.argument("y", IntegerArgumentType.integer())
                                        .then(CommandManager.argument("z", IntegerArgumentType.integer())
                                                .then(CommandManager.argument("mode", StringArgumentType.word())
                                                        .then(CommandManager.argument("settings", StringArgumentType.greedyString())
                                                                .executes(context -> configureTerminal(
                                                                        context.getSource(),
                                                                        IntegerArgumentType.getInteger(context, "x"),
                                                                        IntegerArgumentType.getInteger(context, "y"),
                                                                        IntegerArgumentType.getInteger(context, "z"),
                                                                        StringArgumentType.getString(context, "mode"),
                                                                        StringArgumentType.getString(context, "settings")))))))));
    }

    private static int configureTerminal(ServerCommandSource source, int x, int y, int z,
                                          String mode, String settings) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        BlockPos pos = new BlockPos(x, y, z);
        if (source.getWorld().getBlockState(pos.up()).isAir()) {
            source.sendError(Text.literal("A transponder terminal must be directly beneath a rail/block."));
            return 0;
        }
        if (!(source.getWorld().getBlockEntity(pos) instanceof TransponderBlockEntity terminal)) {
            source.sendError(Text.literal("No MTR4-ATC transponder terminal exists at " + pos.toShortString()));
            return 0;
        }
        try {
            if ("static".equalsIgnoreCase(mode)) {
                int value = Integer.parseInt(settings.trim());
                terminal.configureStatic(terminal.getTransponderId(), value);
                source.sendFeedback(() -> Text.literal("Static terminal configured: " + value), false);
                return 1;
            }
            if ("dynamic".equalsIgnoreCase(mode)) {
                String[] parts = settings.trim().split("\\s+", 3);
                if (parts.length != 3) throw new IllegalArgumentException(
                        "Dynamic settings format: <clearValue> <unknownSafeValue> <maxDistance:value,...>");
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
                DynamicSignalProfile profile = new DynamicSignalProfile(bands, clearValue, unknownValue);
                terminal.configureDynamic(terminal.getTransponderId(), profile);
                source.sendFeedback(() -> Text.literal(
                        "Dynamic terminal configured with " + profile.bands().size()
                                + " distance bands. Unknown MTR observations use safe value "
                                + profile.unknownValue() + "."), false);
                return 1;
            }
            throw new IllegalArgumentException("Mode must be static or dynamic");
        } catch (RuntimeException exception) {
            source.sendError(Text.literal("Terminal configuration rejected: " + exception.getMessage()));
            return 0;
        }
    }
}
