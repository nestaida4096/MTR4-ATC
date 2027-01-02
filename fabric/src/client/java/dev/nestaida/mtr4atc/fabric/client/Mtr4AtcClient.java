package dev.nestaida.mtr4atc.fabric.client;

import dev.nestaida.mtr4atc.fabric.TransponderBrushItem;
import dev.nestaida.mtr4atc.fabric.TransponderBlockEntity;
import dev.nestaida.mtr4atc.fabric.TransponderConfigurationNetworking;
import dev.nestaida.mtr4atc.fabric.client.api.VehicleSignalStateApi;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.mtr.core.data.Rail;
import org.mtr.core.tool.Vector;
import org.mtr.mod.client.MinecraftClientData;

public final class Mtr4AtcClient implements ClientModInitializer {
    private static final double RAIL_PICK_RANGE = 6.0;
    private static final double RAIL_PICK_RADIUS_SQUARED = 0.36 * 0.36;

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
            if (!world.isClient || !(player.getStackInHand(hand).getItem() instanceof TransponderBrushItem))
                return ActionResult.PASS;
            // Direct terminal interaction must take precedence over rail-curve picking.
            // The rail lies above the terminal, beyond the block-hit ray endpoint.
            if (world.getBlockEntity(hit.getBlockPos()) instanceof TransponderBlockEntity terminal) {
                Vec3d anchor = new Vec3d(terminal.getAnchorX(), terminal.getAnchorY(), terminal.getAnchorZ());
                MinecraftClient.getInstance().setScreen(new TransponderConfigScreen(hit.getBlockPos(), anchor, terminal.isRailCircuit()));
                return ActionResult.SUCCESS;
            }
            double visibleRange = player.getCameraPosVec(1.0F).distanceTo(hit.getPos());
            return openRailConfig(player, world, visibleRange) ? ActionResult.SUCCESS : ActionResult.PASS;
        });
        UseItemCallback.EVENT.register((player, world, hand) -> {
            ItemStack stack = player.getStackInHand(hand);
            if (!world.isClient || !(stack.getItem() instanceof TransponderBrushItem))
                return TypedActionResult.pass(stack);
            return openRailConfig(player, world, RAIL_PICK_RANGE)
                    ? TypedActionResult.success(stack, true)
                    : TypedActionResult.pass(stack);
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> VehicleSignalStateApi.clearPending());
    }

    /**
     * MTR rails are continuous Rail/RailMath curves between BlockNode endpoints, not a
     * sequence of selectable rail blocks. Sample the authoritative client rail geometry
     * against the player's look ray so a point between nodes can be selected.
     */
    private static boolean openRailConfig(PlayerEntity player, World world, double maxRange) {
        Vec3d anchor = findRailPoint(player, maxRange);
        if (anchor == null) return false;
        BlockPos terminalPos = BlockPos.ofFloored(anchor.x, anchor.y - 1.0, anchor.z);
        if (!(world.getBlockEntity(terminalPos) instanceof TransponderBlockEntity)) return false;
        MinecraftClient.getInstance().setScreen(new TransponderConfigScreen(terminalPos, anchor, ((TransponderBlockEntity) world.getBlockEntity(terminalPos)).isRailCircuit()));
        return true;
    }

    private static Vec3d findRailPoint(PlayerEntity player, double maxRange) {
        Vec3d rayStart = player.getCameraPosVec(1.0F);
        Vec3d rayEnd = rayStart.add(player.getRotationVec(1.0F).multiply(Math.min(RAIL_PICK_RANGE, maxRange)));
        Vec3d bestPoint = null;
        double bestDistanceSquared = RAIL_PICK_RADIUS_SQUARED;

        for (Rail rail : MinecraftClientData.getInstance().rails) {
            if (rail.railMath.getShape() == Rail.Shape.CABLE) continue;
            double length = rail.railMath.getLength();
            if (!Double.isFinite(length) || length <= 0) continue;
            int samples = Math.max(1, Math.min(4096, (int) Math.ceil(length / 0.15)));
            for (int i = 0; i <= samples; i++) {
                double distance = length * i / samples;
                Vector sample = rail.railMath.getPosition(distance, false);
                Vec3d point = new Vec3d(sample.x(), sample.y(), sample.z());
                double distanceSquared = distanceSquaredToSegment(point, rayStart, rayEnd);
                if (distanceSquared < bestDistanceSquared) {
                    bestDistanceSquared = distanceSquared;
                    bestPoint = point;
                }
            }
        }
        return bestPoint;
    }

    private static double distanceSquaredToSegment(Vec3d point, Vec3d start, Vec3d end) {
        Vec3d segment = end.subtract(start);
        double lengthSquared = segment.lengthSquared();
        if (lengthSquared < 1.0E-12) return point.squaredDistanceTo(start);
        double t = MathHelper.clamp(point.subtract(start).dotProduct(segment) / lengthSquared, 0.0, 1.0);
        return point.squaredDistanceTo(start.add(segment.multiply(t)));
    }
}
