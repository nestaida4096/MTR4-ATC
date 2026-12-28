package dev.nestaida.mtr4atc.fabric;

import com.mojang.brigadier.CommandDispatcher;
import dev.nestaida.mtr4atc.fabric.tsc.VehicleCommandDispatcher;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

/** Player-operated acknowledgement for a latched manual ATC stop. */
public final class ManualAtcResetCommand {
    private ManualAtcResetCommand() {}

    public static void register(CommandDispatcher<ServerCommandSource> dispatcher) {
        dispatcher.register(CommandManager.literal("atc-reset")
                .requires(source -> source.getEntity() instanceof ServerPlayerEntity)
                .executes(context -> {
                    var player = context.getSource().getPlayer();
                    if (VehicleCommandDispatcher.requestManualStopRecovery(player)) {
                        context.getSource().sendFeedback(
                                () -> Text.literal("ATC manual recovery request submitted."), false);
                        return 1;
                    }
                    context.getSource().sendError(Text.literal(
                            "No tracked MTR vehicle is currently being driven by you."));
                    return 0;
                }));
    }
}
