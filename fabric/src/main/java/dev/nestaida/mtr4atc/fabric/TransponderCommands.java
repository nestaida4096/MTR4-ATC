package dev.nestaida.mtr4atc.fabric;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

public final class TransponderCommands {
    private TransponderCommands() {}

    public static void register(CommandDispatcher<ServerCommandSource> dispatcher) {
        LiteralArgumentBuilder<ServerCommandSource> root = CommandManager.literal("mtr4atc")
                .requires(source -> source.hasPermissionLevel(2));
        root.then(sectionCommand());
        root.then(signalCommand());
        dispatcher.register(root);
    }

    private static LiteralArgumentBuilder<ServerCommandSource> sectionCommand() {
        var x = CommandManager.argument("x", IntegerArgumentType.integer());
        var y = CommandManager.argument("y", IntegerArgumentType.integer());
        var z = CommandManager.argument("z", IntegerArgumentType.integer());
        var id = CommandManager.argument("id", StringArgumentType.word())
                .executes(context -> configureSection(context));
        z.then(id);
        y.then(z);
        x.then(y);
        return CommandManager.literal("section").then(x);
    }

    private static LiteralArgumentBuilder<ServerCommandSource> signalCommand() {
        var x = CommandManager.argument("x", IntegerArgumentType.integer());
        var y = CommandManager.argument("y", IntegerArgumentType.integer());
        var z = CommandManager.argument("z", IntegerArgumentType.integer());
        var value = CommandManager.argument("value", IntegerArgumentType.integer())
                .executes(context -> configureSignal(context));
        z.then(value);
        y.then(z);
        x.then(y);
        return CommandManager.literal("signal").then(x);
    }

    private static int configureSection(CommandContext<ServerCommandSource> context) {
        ServerCommandSource source = context.getSource();
        BlockPos pos = position(context);
        BlockEntity entity = source.getWorld().getBlockEntity(pos);
        if (!(entity instanceof TrackSectionBlockEntity section)) {
            source.sendError(Text.literal("No MTR4-ATC track section at " + pos));
            return 0;
        }
        String id = StringArgumentType.getString(context, "id");
        section.configure(id);
        source.sendFeedback(() -> Text.literal("Track section at " + pos + " now uses ID " + id), false);
        return 1;
    }

    private static int configureSignal(CommandContext<ServerCommandSource> context) {
        ServerCommandSource source = context.getSource();
        BlockPos pos = position(context);
        BlockEntity entity = source.getWorld().getBlockEntity(pos);
        if (!(entity instanceof TransponderBlockEntity transponder)) {
            source.sendError(Text.literal("No MTR4-ATC transponder at " + pos));
            return 0;
        }
        int value = IntegerArgumentType.getInteger(context, "value");
        transponder.configure(transponder.getTransponderId(), value);
        source.sendFeedback(() -> Text.literal("Transponder " + transponder.getTransponderId()
                + " at " + pos + " now transmits integer " + value), false);
        return 1;
    }

    private static BlockPos position(CommandContext<ServerCommandSource> context) {
        return new BlockPos(
                IntegerArgumentType.getInteger(context, "x"),
                IntegerArgumentType.getInteger(context, "y"),
                IntegerArgumentType.getInteger(context, "z"));
    }
}
