package dev.nestaida.mtr4atc.fabric;
import dev.nestaida.mtr4atc.common.BlockSectionId; import net.minecraft.block.BlockState; import net.minecraft.block.entity.BlockEntity; import net.minecraft.nbt.NbtCompound; import net.minecraft.server.world.ServerWorld; import net.minecraft.util.math.BlockPos;
public final class TrackSectionBlockEntity extends BlockEntity {
 private String sectionId;
 public TrackSectionBlockEntity(BlockPos pos,BlockState state){super(Mtr4AtcFabric.TRACK_SECTION_ENTITY,pos,state); sectionId="sec-"+java.util.UUID.randomUUID().toString().replace("-", "").substring(0,16);}
 public String getSectionId(){return sectionId;}
 public void configure(String id){sectionId=new BlockSectionId(id).value(); markDirty(); if(world instanceof ServerWorld sw){TrackSectionRegistry.refresh(sw,this); world.updateListeners(pos,getCachedState(),getCachedState(),3);}}
 protected void writeNbt(NbtCompound nbt){super.writeNbt(nbt); nbt.putString("SectionId",sectionId);}
 public void readNbt(NbtCompound nbt){super.readNbt(nbt); if(nbt.contains("SectionId")) sectionId=nbt.getString("SectionId");}
}
