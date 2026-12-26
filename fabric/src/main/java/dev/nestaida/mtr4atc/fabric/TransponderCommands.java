package dev.nestaida.mtr4atc.fabric;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.text.Text;

/** Retains only the vehicle-profile reload command; operator route setup is GUI-only. */
public final class TransponderCommands {
    private TransponderCommands() {}

    public static void register(CommandDispatcher<ServerCommandSource> dispatcher) {
        dispatcher.register(CommandManager.literal("mtr4atc")
                .requires(source -> source.hasPermissionLevel(2))
                .then(CommandManager.literal("reload").executes(context -> {
                    VehicleScriptRuntime.load();
                    context.getSource().sendFeedback(
                            () -> Text.literal("MTR4-ATC vehicle profiles reloaded"), false);
                    return 1;
                })));
    }
}
