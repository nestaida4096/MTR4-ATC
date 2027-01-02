package dev.nestaida.mtr4atc.fabric;

import dev.nestaida.mtr4atc.fabric.tsc.VehicleCommandDispatcher;
import dev.nestaida.mtr4atc.fabric.tsc.VehicleSnapshotBridge;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Fabric entrypoint. Runtime integration is limited to manually placed transponder terminals. */
public final class Mtr4AtcFabric implements ModInitializer {
    public static final String MOD_ID = "mtr4_atc";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
    public static final Block TRANSPONDER = Registry.register(
            Registries.BLOCK, id("transponder"),
            new TransponderBlock(AbstractBlock.Settings.create().strength(2.0f).requiresTool()));
    public static final Block RAIL_CIRCUIT = Registry.register(
            Registries.BLOCK, id("rail_circuit"),
            new RailCircuitBlock(AbstractBlock.Settings.create().strength(2.0f).requiresTool()));
    public static final Item RAIL_CIRCUIT_ITEM = Registry.register(
            Registries.ITEM, id("rail_circuit"), new TransponderBlockItem(RAIL_CIRCUIT, new Item.Settings()));
    public static final Item TRANSPONDER_ITEM = Registry.register(
            Registries.ITEM, id("transponder"), new TransponderBlockItem(TRANSPONDER, new Item.Settings()));
    public static final Item TRANSPONDER_BRUSH = Registry.register(
            Registries.ITEM, id("transponder_brush"), new TransponderBrushItem(new Item.Settings().maxCount(1)));
    public static final BlockEntityType<TransponderBlockEntity> TRANSPONDER_ENTITY =
            Registry.register(Registries.BLOCK_ENTITY_TYPE, id("transponder"),
                    BlockEntityType.Builder.create(TransponderBlockEntity::new, TRANSPONDER, RAIL_CIRCUIT).build(null));

    @Override
    public void onInitialize() {
        VehicleSignalStateNetworking.register();
        TransponderConfigurationNetworking.register();
        ScriptPackTransferNetworking.register();
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            TransponderCommands.register(dispatcher);
            ManualAtcResetCommand.register(dispatcher);
        });
        ServerChunkEvents.CHUNK_LOAD.register(TransponderRegistry::onChunkLoad);
        ServerChunkEvents.CHUNK_UNLOAD.register(TransponderRegistry::onChunkUnload);
        ServerTickEvents.END_SERVER_TICK.register(server -> VehicleSnapshotBridge.drainOnServerThread());
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            TransponderRegistry.loadServer(server);
            VehicleScriptRuntime.load();
            ScriptPackTransferNetworking.reloadApprovals();
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            VehicleSnapshotBridge.clear();
            VehicleCommandDispatcher.clear();
            VehicleSignalStateNetworking.clear();
            ScriptPackTransferNetworking.clear();
        });
        LOGGER.info("MTR4-ATC initialized: ground transponders and continuously transmitting rail circuits; MTR owns route authority");
    }

    public static Identifier id(String path) { return new Identifier(MOD_ID, path); }
}
