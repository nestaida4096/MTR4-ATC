package dev.nestaida.mtr4atc.fabric;
import net.minecraft.block.*; import net.minecraft.block.entity.*; import net.minecraft.server.world.ServerWorld; import net.minecraft.util.math.BlockPos; import net.minecraft.world.World; import org.jetbrains.annotations.Nullable;
public final class TrackSectionBlock extends Block implements BlockEntityProvider {
 public TrackSectionBlock(Settings settings){super(settings);}
 public void onBlockAdded(BlockState state,World world,BlockPos pos,BlockState oldState,boolean notify){super.onBlockAdded(state,world,pos,oldState,notify);if(world instanceof ServerWorld sw&&world.getBlockEntity(pos) instanceof TrackSectionBlockEntity marker)TrackSectionRegistry.refresh(sw,marker);}
 public BlockEntity createBlockEntity(BlockPos pos,BlockState state){return new TrackSectionBlockEntity(pos,state);}
 public BlockRenderType getRenderType(BlockState state){return BlockRenderType.MODEL;}
 public void onStateReplaced(BlockState state,World world,BlockPos pos,BlockState next,boolean moved){if(!state.isOf(next.getBlock())&&world instanceof ServerWorld sw) TrackSectionRegistry.remove(sw,pos); super.onStateReplaced(state,world,pos,next,moved);}
 @Nullable public <T extends BlockEntity> BlockEntityTicker<T> getTicker(World world,BlockState state,BlockEntityType<T> type){return null;}
}
