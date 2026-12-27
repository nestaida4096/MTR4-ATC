package dev.nestaida.mtr4atc.fabric.client;

import dev.nestaida.mtr4atc.fabric.client.api.VehicleSignalStateApi;
import dev.nestaida.mtr4atc.fabric.TransponderBrushItem;
import dev.nestaida.mtr4atc.fabric.TransponderBlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ActionResult;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

/** Registers the public read-only signal-state API. No route/graph management UI remains active. */
public final class Mtr4AtcClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        VehicleSignalStateApi.registerReceiver();
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) ->
                client.execute(() -> ScriptPackClientTransfer.offer(client)));
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (!world.isClient) return ActionResult.PASS;
            ItemStack stack = player.getStackInHand(hand);
            if (!(stack.getItem() instanceof TransponderBrushItem)) return ActionResult.PASS;
            if (world.getBlockEntity(hit.getBlockPos()) instanceof TransponderBlockEntity) {
                MinecraftClient.getInstance().setScreen(new TransponderConfigScreen(hit.getBlockPos()));
                return ActionResult.SUCCESS;
            }
            return ActionResult.PASS;
        });
        ClientPlayConnectionEvents.DISCONNECT.register(
                (handler, client) -> VehicleSignalStateApi.clearPending());
    }
}
