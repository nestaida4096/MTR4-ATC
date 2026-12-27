package dev.nestaida.mtr4atc.fabric.client;

import dev.nestaida.mtr4atc.fabric.TransponderBrushItem;
import dev.nestaida.mtr4atc.fabric.TransponderBlockEntity;
import dev.nestaida.mtr4atc.fabric.TransponderConfigurationNetworking;
import dev.nestaida.mtr4atc.fabric.client.api.VehicleSignalStateApi;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.ActionResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

public final class Mtr4AtcClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        VehicleSignalStateApi.registerReceiver();
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) ->
                client.execute(() -> ScriptPackClientTransfer.offer(client)));
        ClientPlayNetworking.registerGlobalReceiver(TransponderConfigurationNetworking.SAVE_RESULT,
                (client, handler, buf, responseSender) -> {
                    boolean success = buf.readBoolean();
                    String message = buf.readString(256);
                    client.execute(() -> {
                        if (client.currentScreen instanceof TransponderConfigScreen screen)
                            screen.setSaveResult(success, message);
                    });
                });
        ClientPlayNetworking.registerGlobalReceiver(TransponderConfigurationNetworking.LOAD_RESULT,
                (client, handler, buf, responseSender) -> {
                    boolean success = buf.readBoolean();
                    String message = buf.readString(256);
                    String mode = buf.readString(16);
                    String settings = buf.readString(2048);
                    client.execute(() -> {
                        if (client.currentScreen instanceof TransponderConfigScreen screen)
                            screen.setLoadedConfig(success, message, mode, settings);
                    });
                });
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (!world.isClient) return ActionResult.PASS;
            ItemStack stack = player.getStackInHand(hand);
            if (!(stack.getItem() instanceof TransponderBrushItem)) return ActionResult.PASS;
            BlockPos railPos = hit.getBlockPos();
            BlockPos terminalPos = railPos.down();
            if (world.getBlockEntity(terminalPos) instanceof TransponderBlockEntity) {
                Vec3d hitPoint = hit.getPos();
                Vec3d railAnchor = new Vec3d(hitPoint.x, railPos.getY() + 1.0, hitPoint.z);
                MinecraftClient.getInstance().setScreen(new TransponderConfigScreen(terminalPos, railAnchor));
                return ActionResult.SUCCESS;
            }
            return ActionResult.PASS;
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> VehicleSignalStateApi.clearPending());
    }
}
