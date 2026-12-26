package dev.nestaida.mtr4atc.fabric;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockEntity;
import net.minecraft.block.BlockEntityProvider;
import net.minecraft.block.BlockRenderType;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntityTicker;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.block.entity.BlockEntityType.Builder;
import net.minecraft.block.entity.BlockEntityType.BlockEntitySupplier;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class Mtr4AtcFabric implements ModInitializer {
    public static final String MOD_ID = "mtr4_atc";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
    public static final Block TRANSPONDER = Registry.register(
            Registries.BLOCK, id("transponder"),
            new TransponderBlock(AbstractBlock.Settings.create().strength(2.0f).requiresTool())
    );
    public static final BlockEntityType<TransponderBlockEntity> TRANSPONDER_ENTITY = Registry.register(
            Registries.BLOCK_ENTITY_TYPE, id("transponder"),
            BlockEntityType.Builder.create(TransponderBlockEntity::new, TRANSPONDER).build(null)
    );

    @Override
    public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                TransponderCommands.register(dispatcher));
        LOGGER.info("MTR4-ATC initialized: ground-side transponder prototype loaded");
    }

    public static Identifier id(String path) { return new Identifier(MOD_ID, path); }
}
