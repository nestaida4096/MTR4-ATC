package dev.nestaida.mtr4atc.fabric;

import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.util.math.BlockPos;

/** Track-circuit transmitter sharing the ground transponder's configuration and data format. */
public final class RailCircuitBlock extends TransponderBlock {
    public RailCircuitBlock(Settings settings) { super(settings); }

    @Override
    public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        return new TransponderBlockEntity(pos, state);
    }
}
