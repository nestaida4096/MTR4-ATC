package dev.nestaida.mtr4atc.fabric;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.nestaida.mtr4atc.common.BlockSectionId;
import dev.nestaida.mtr4atc.common.SignalAspect;
import dev.nestaida.mtr4atc.common.SignalOutputTable;
import dev.nestaida.mtr4atc.common.SignalValue;
import dev.nestaida.mtr4atc.fabric.tsc.VehicleSnapshotBridge;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public final class TransponderCommands {
    private TransponderCommands() {}

    public static void register(CommandDispatcher<ServerCommandSource> dispatcher) {
        LiteralArgumentBuilder<ServerCommandSource> root = CommandManager.literal("mtr4atc").requires(source -> source.hasPermissionLevel(2));
        root.then(sectionCommand());
        root.then(signalCommand());
        root.then(transponderCommand());
        root.then(routeCommand());
        root.then(CommandManager.literal("reload").executes(context -> {
            VehicleScriptRuntime.load();
            context.getSource().sendFeedback(() -> Text.literal("MTR4-ATC vehicle profiles reloaded"), false);
            return 1;
        }));
        dispatcher.register(root);
    }

    private static LiteralArgumentBuilder<ServerCommandSource> sectionCommand() {
        var x=CommandManager.argument("x",IntegerArgumentType.integer());var y=CommandManager.argument("y",IntegerArgumentType.integer());var z=CommandManager.argument("z",IntegerArgumentType.integer());
        z.then(CommandManager.argument("id",StringArgumentType.word()).executes(TransponderCommands::configureSection));y.then(z);x.then(y);return CommandManager.literal("section").then(x);
    }
    private static LiteralArgumentBuilder<ServerCommandSource> signalCommand() {
        var x=CommandManager.argument("x",IntegerArgumentType.integer());var y=CommandManager.argument("y",IntegerArgumentType.integer());var z=CommandManager.argument("z",IntegerArgumentType.integer());
        z.then(CommandManager.argument("value",IntegerArgumentType.integer()).executes(TransponderCommands::configureSignal));y.then(z);x.then(y);return CommandManager.literal("signal").then(x);
    }
    private static LiteralArgumentBuilder<ServerCommandSource> transponderCommand() {
        var x=CommandManager.argument("x",IntegerArgumentType.integer());var y=CommandManager.argument("y",IntegerArgumentType.integer());var z=CommandManager.argument("z",IntegerArgumentType.integer());
        var id=CommandManager.argument("id",StringArgumentType.word());id.then(CommandManager.argument("value",IntegerArgumentType.integer()).executes(TransponderCommands::configureTransponder));z.then(id);y.then(z);x.then(y);return CommandManager.literal("transponder").then(x);
    }
    private static LiteralArgumentBuilder<ServerCommandSource> routeCommand() {
        var routeId=CommandManager.argument("routeId",StringArgumentType.word());var transponderId=CommandManager.argument("transponderId",StringArgumentType.word());
        var protectedId=CommandManager.argument("protectedSection",StringArgumentType.word());var nextId=CommandManager.argument("nextSection",StringArgumentType.word());
        var sections=CommandManager.argument("sectionsCsv",StringArgumentType.word());var conflicts=CommandManager.argument("conflictsCsv",StringArgumentType.word());
        var stop=CommandManager.argument("stop",IntegerArgumentType.integer());var caution=CommandManager.argument("caution",IntegerArgumentType.integer());
        var proceed=CommandManager.argument("proceed",IntegerArgumentType.integer()).executes(TransponderCommands::configureRoute);
        caution.then(proceed);stop.then(caution);conflicts.then(stop);sections.then(conflicts);nextId.then(sections);protectedId.then(nextId);transponderId.then(protectedId);routeId.then(transponderId);
        return CommandManager.literal("route").then(routeId);
    }

    private static int configureSection(CommandContext<ServerCommandSource> context) {
        ServerCommandSource source=context.getSource();BlockPos pos=position(context);BlockEntity entity=source.getWorld().getBlockEntity(pos);
        if(!(entity instanceof TrackSectionBlockEntity section)){source.sendError(Text.literal("No MTR4-ATC track section at "+pos));return 0;}
        String id=StringArgumentType.getString(context,"id");section.configure(id);source.sendFeedback(()->Text.literal("Track section at "+pos+" now uses ID "+id),false);return 1;
    }
    private static int configureSignal(CommandContext<ServerCommandSource> context) {
        ServerCommandSource source=context.getSource();BlockPos pos=position(context);BlockEntity entity=source.getWorld().getBlockEntity(pos);
        if(!(entity instanceof TransponderBlockEntity transponder)){source.sendError(Text.literal("No MTR4-ATC transponder at "+pos));return 0;}
        int value=IntegerArgumentType.getInteger(context,"value");transponder.configure(transponder.getTransponderId(),value);
        source.sendFeedback(()->Text.literal("Transponder "+transponder.getTransponderId()+" at "+pos+" now transmits integer "+value),false);return 1;
    }
    private static int configureTransponder(CommandContext<ServerCommandSource> context) {
        ServerCommandSource source=context.getSource();BlockPos pos=position(context);BlockEntity entity=source.getWorld().getBlockEntity(pos);
        if(!(entity instanceof TransponderBlockEntity transponder)){source.sendError(Text.literal("No MTR4-ATC transponder at "+pos));return 0;}
        String id=StringArgumentType.getString(context,"id");int value=IntegerArgumentType.getInteger(context,"value");transponder.configure(id,value);
        source.sendFeedback(()->Text.literal("Configured transponder "+id+" at "+pos+" with fallback integer "+value),false);return 1;
    }
    private static int configureRoute(CommandContext<ServerCommandSource> context) {
        ServerCommandSource source=context.getSource();
        try {
            String routeId=StringArgumentType.getString(context,"routeId"),transponderId=StringArgumentType.getString(context,"transponderId");
            BlockSectionId protectedId=new BlockSectionId(StringArgumentType.getString(context,"protectedSection"));
            String nextRaw=StringArgumentType.getString(context,"nextSection");BlockSectionId nextId=nextRaw.equals("-")?null:new BlockSectionId(nextRaw);
            Set<BlockSectionId> sections=csv(StringArgumentType.getString(context,"sectionsCsv")).stream().map(BlockSectionId::new).collect(Collectors.toUnmodifiableSet());
            Set<String> conflicts=csv(StringArgumentType.getString(context,"conflictsCsv"));
            SignalOutputTable outputs=new SignalOutputTable(Map.of(SignalAspect.STOP,new SignalValue(IntegerArgumentType.getInteger(context,"stop")),SignalAspect.CAUTION,new SignalValue(IntegerArgumentType.getInteger(context,"caution")),SignalAspect.PROCEED,new SignalValue(IntegerArgumentType.getInteger(context,"proceed"))));
            String dimension=source.getWorld().getRegistryKey().getValue().toString();
            VehicleSnapshotBridge.configureRoute(dimension,transponderId,routeId,sections,conflicts,protectedId,nextId,outputs);
            source.sendFeedback(()->Text.literal("Configured route "+routeId+" for transponder "+transponderId),false);return 1;
        } catch(RuntimeException exception){source.sendError(Text.literal("Route configuration rejected: "+exception.getMessage()));return 0;}
    }
    private static Set<String> csv(String value){if(value.equals("-"))return Set.of();return Arrays.stream(value.split(",")).map(String::trim).filter(part->!part.isEmpty()).collect(Collectors.toUnmodifiableSet());}
    private static BlockPos position(CommandContext<ServerCommandSource> context){return new BlockPos(IntegerArgumentType.getInteger(context,"x"),IntegerArgumentType.getInteger(context,"y"),IntegerArgumentType.getInteger(context,"z"));}
}