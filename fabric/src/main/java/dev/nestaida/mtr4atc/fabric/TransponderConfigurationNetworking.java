package dev.nestaida.mtr4atc.fabric;

import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

/** Owner-checked server endpoint for brush-based terminal configuration. */
public final class TransponderConfigurationNetworking {
    public static final Identifier SAVE = Mtr4AtcFabric.id("transponder_config_save");
    private TransponderConfigurationNetworking() {}

    public static void register() {
        ServerPlayNetworking.registerGlobalReceiver(SAVE, (server, player, handler, buf, responseSender) -> {
            BlockPos pos = buf.readBlockPos();
            String mode = buf.readString(16);
            String settings = buf.readString(2048);
            server.execute(() -> {
                if (!player.getWorld().isChunkLoaded(pos)) return;
                if (!(player.getWorld().getBlockEntity(pos) instanceof TransponderBlockEntity terminal)) return;
                if (!terminal.isOwner(player.getUuid())) {
                    Mtr4AtcFabric.LOGGER.warn("Rejected non-owner transponder edit by {} at {}",
                            player.getGameProfile().getName(), pos);
                    return;
                }
                if (player.getWorld().getBlockState(pos.up()).isAir()) return;
                try {
                    TransponderCommands.applySettings(terminal, mode, settings);
                } catch (RuntimeException invalid) {
                    Mtr4AtcFabric.LOGGER.warn("Rejected invalid transponder configuration at {}: {}",
                            pos, invalid.getMessage());
                }
            });
        });
    }
}
