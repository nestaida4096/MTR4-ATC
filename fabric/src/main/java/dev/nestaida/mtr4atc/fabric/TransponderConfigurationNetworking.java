package dev.nestaida.mtr4atc.fabric;

import dev.nestaida.mtr4atc.common.DistanceSignalBand;
import dev.nestaida.mtr4atc.common.DynamicBlockSignalBand;
import dev.nestaida.mtr4atc.common.TransponderMode;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

public final class TransponderConfigurationNetworking {
    public static final Identifier SAVE = Mtr4AtcFabric.id("transponder_config_save");
    public static final Identifier SAVE_RESULT = Mtr4AtcFabric.id("transponder_config_save_result");
    public static final Identifier LOAD = Mtr4AtcFabric.id("transponder_config_load");
    public static final Identifier LOAD_RESULT = Mtr4AtcFabric.id("transponder_config_load_result");
    private TransponderConfigurationNetworking() {}

    public static void register() {
        ServerPlayNetworking.registerGlobalReceiver(LOAD, (server, player, handler, buf, responseSender) -> {
            BlockPos pos = buf.readBlockPos();
            server.execute(() -> {
                PacketByteBuf response = PacketByteBufs.create();
                if (!player.getWorld().isChunkLoaded(pos)
                        || !(player.getWorld().getBlockEntity(pos) instanceof TransponderBlockEntity terminal)
                        || !terminal.isOwner(player.getUuid())) {
                    response.writeBoolean(false);
                    response.writeString("設定を読み込めません: 設置者または地上子を確認してください", 256);
                    response.writeString("static", 16);
                    response.writeString("0", 2048);
                } else {
                    response.writeBoolean(true);
                    response.writeString("保存済み設定を読み込みました", 256);
                    response.writeString(terminal.getMode() == TransponderMode.DYNAMIC_BLOCKS ? "dynamic-blocks" : terminal.getMode().name().toLowerCase(), 16);
                    response.writeString(encodeSettings(terminal), 2048);
                }
                ServerPlayNetworking.send(player, LOAD_RESULT, response);
            });
        });
        ServerPlayNetworking.registerGlobalReceiver(SAVE, (server, player, handler, buf, responseSender) -> {
            BlockPos terminalPos = buf.readBlockPos();
            double anchorX = buf.readDouble(), anchorY = buf.readDouble(), anchorZ = buf.readDouble();
            String mode = buf.readString(16);
            String settings = buf.readString(2048);
            server.execute(() -> {
                String result;
                boolean success = false;
                try {
                    if (!player.getWorld().isChunkLoaded(terminalPos)) throw new IllegalArgumentException("地上子チャンクが読み込まれていません");
                    if (!(player.getWorld().getBlockEntity(terminalPos) instanceof TransponderBlockEntity terminal))
                        throw new IllegalArgumentException("地上子ブロックが見つかりません");
                    if (!terminal.isOwner(player.getUuid())) throw new IllegalArgumentException("設置者本人のみ設定できます");
                    BlockPos railPos = terminalPos.up();
                    if (player.squaredDistanceTo(anchorX, anchorY, anchorZ) > 64.0)
                        throw new IllegalArgumentException("設定位置がプレイヤーの操作範囲外です");
                    if (anchorX < railPos.getX() || anchorX > railPos.getX() + 1
                            || anchorY < railPos.getY() || anchorY > railPos.getY() + 1
                            || anchorZ < railPos.getZ() || anchorZ > railPos.getZ() + 1)
                        throw new IllegalArgumentException("設定位置がレールブロックの範囲外です");
                    TransponderCommands.applySettings(terminal, mode, settings);
                    terminal.setAnchor(anchorX, anchorY, anchorZ);
                    result = "保存成功: " + terminal.getMode().name() + " / ID=" + terminal.getTransponderId();
                    success = true;
                } catch (RuntimeException invalid) {
                    result = "保存失敗: " + invalid.getMessage();
                    Mtr4AtcFabric.LOGGER.warn("Rejected transponder configuration at {}: {}", terminalPos, invalid.getMessage());
                }
                PacketByteBuf response = PacketByteBufs.create();
                response.writeBoolean(success);
                response.writeString(result, 256);
                ServerPlayNetworking.send(player, SAVE_RESULT, response);
            });
        });
    }

    private static String encodeSettings(TransponderBlockEntity terminal) {
        if (terminal.getMode() == TransponderMode.STATIC) return Integer.toString(terminal.getSignalValue());
        if (terminal.getMode() == TransponderMode.DYNAMIC_BLOCKS) {
            var profile = terminal.getDynamicBlockProfile();
            StringBuilder value = new StringBuilder().append(profile.clearValue()).append(' ')
                    .append(profile.unknownValue()).append(' ');
            for (int i = 0; i < profile.bands().size(); i++) {
                DynamicBlockSignalBand band = profile.bands().get(i);
                if (i > 0) value.append(',');
                value.append(band.maximumBlockCount()).append(':').append(band.signalValue());
            }
            return value.toString();
        }
        var profile = terminal.getDynamicProfile();
        StringBuilder value = new StringBuilder().append(profile.clearValue()).append(' ')
                .append(profile.unknownValue()).append(' ');
        for (int i = 0; i < profile.bands().size(); i++) {
            DistanceSignalBand band = profile.bands().get(i);
            if (i > 0) value.append(',');
            value.append(band.maximumDistanceMeters()).append(':').append(band.signalValue());
        }
        return value.toString();
    }
}
