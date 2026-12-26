package dev.nestaida.mtr4atc.fabric;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.command.CommandManager;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

public final class TransponderCommands {
    private TransponderCommands() { }

    public static void register(CommandDispatcher<ServerCommandSource> dispatcher) {
        dispatcher.register(CommandManager.literal("mtr4atc")
                .requires(source -> source.hasPermissionLevel(2))
                .then(CommandManager.literal("section")
                        .then(CommandManager.argument("x", IntegerArgumentType.integer())
                                .then(CommandManager.argument("y", IntegerArgumentType.integer())
                                        .then(CommandManager.argument("z", IntegerArgumentType.integer())
                                                .then(CommandManager.argument("id", StringArgumentType.word())
                                                        .executes(context -> {
                                                            ServerCommandSource source = context.getSource();
                                                            BlockPos pos = new BlockPos(
                                                                    IntegerArgumentType.getInteger(context, "x"),
                                                                    IntegerArgumentType.getInteger(context, "y"),
                                                                    IntegerArgumentType.getInteger(context, "z"));
                                                            BlockEntity entity = source.getWorld().getBlockEntity(pos);
                                                            if (!(entity instanceof TrackSectionBlockEntity section)) {
                                                                source.sendError(Text.literal("No MTR4-ATC track section at " + pos));
                                                                return 0;
                                                            }
                                                            String id = StringArgumentType.getString(context, "id");
                                                            section.configure(id);
                                                            source.sendFeedback(() -> Text.literal("Track section at " + pos + " now uses ID " + id), false);
                                                            return 1;
                                                        })))))
                .then(CommandManager.literal("signal")
                        .then(CommandManager.argument("x", IntegerArgumentType.integer())
                                .then(CommandManager.argument("y", IntegerArgumentType.integer())
                                        .then(CommandManager.argument("z", IntegerArgumentType.integer())
                                                .then(CommandManager.argument("value", IntegerArgumentType.integer())
                                                        .executes(context -> {
                                                            ServerCommandSource source = context.getSource();
                                                            BlockPos pos = new BlockPos(
                                                                    IntegerArgumentType.getInteger(context, "x"),
                                                                    IntegerArgumentType.getInteger(context, "y"),
                                                                    IntegerArgumentType.getInteger(context, "z"));
                                                            BlockEntity entity = source.getWorld().getBlockEntity(pos);
                                                            if (!(entity instanceof TransponderBlockEntity transponder)) {
                                                                source.sendError(Text.literal("No MTR4-ATC transponder at " + pos));
                                                                return 0;
                                                            }
                                                            int value = IntegerArgumentType.getInteger(context, "value");
                                                            transponder.configure(transponder.getTransponderId(), value);
                                                            source.sendFeedback(() -> Text.literal("Transponder " + transponder.getTransponderId() + " at " + pos + " now transmits integer " + value), false);
                                                            return 1;
                                                        })))))));
    }
}
