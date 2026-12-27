package dev.nestaida.mtr4atc.fabric;

import dev.nestaida.mtr4atc.fabric.tsc.VehicleSnapshotBridge;
import dev.nestaida.mtr4atc.fabric.tsc.VehicleCommandDispatcher;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class Mtr4AtcFabric implements ModInitializer {
    public static final String MOD_ID = "mtr4_atc";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
    public static final Block TRACK_SECTION = Registry.register(Registries.BLOCK, id("track_section"), new TrackSectionBlock(AbstractBlock.Settings.create().strength(2.0f).requiresTool()));
    public static final Item TRACK_SECTION_ITEM = Registry.register(Registries.ITEM, id("track_section"), new BlockItem(TRACK_SECTION, new Item.Settings()));
    public static final BlockEntityType<TrackSectionBlockEntity> TRACK_SECTION_ENTITY = Registry.register(Registries.BLOCK_ENTITY_TYPE, id("track_section"), BlockEntityType.Builder.create(TrackSectionBlockEntity::new, TRACK_SECTION).build(null));
    public static final Block TRANSPONDER = Registry.register(Registries.BLOCK, id("transponder"), new TransponderBlock(AbstractBlock.Settings.create().strength(2.0f).requiresTool()));
    public static final Item TRANSPONDER_ITEM = Registry.register(Registries.ITEM, id("transponder"), new BlockItem(TRANSPONDER, new Item.Settings()));
    public static final BlockEntityType<TransponderBlockEntity> TRANSPONDER_ENTITY = Registry.register(Registries.BLOCK_ENTITY_TYPE, id("transponder"), BlockEntityType.Builder.create(TransponderBlockEntity::new, TRANSPONDER).build(null));

    @Override
    public void onInitialize() {
        AtcConfigurationNetworking.register();
        VehicleSignalStateNetworking.register();
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> TransponderCommands.register(dispatcher));
        ServerChunkEvents.CHUNK_LOAD.register(TransponderRegistry::onChunkLoad);
        ServerChunkEvents.CHUNK_UNLOAD.register(TransponderRegistry::onChunkUnload);
        ServerChunkEvents.CHUNK_LOAD.register(TrackSectionRegistry::onChunkLoad);
        ServerChunkEvents.CHUNK_UNLOAD.register(TrackSectionRegistry::onChunkUnload);
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            VehicleScriptRuntime.load();
            try {
                var routes = RouteConfigStore.load();
                VehicleSnapshotBridge.queueRouteConfigs(routes);
                LOGGER.info("Loaded {} persisted ATC route definitions", routes.size());
            } catch (Exception exception) {
                LOGGER.error("Could not load persisted ATC routes; route activation is disabled until configuration is repaired", exception);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> VehicleSnapshotBridge.drainOnServerThread());
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            VehicleSnapshotBridge.clear();
            VehicleCommandDispatcher.clear();
            VehicleSignalStateNetworking.clear();
        });
        LOGGER.info("MTR4-ATC initialized: server-authoritative transponder and section registries enabled");
    }

    public static Identifier id(String path) { return new Identifier(MOD_ID, path); }
}