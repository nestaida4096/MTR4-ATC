package dev.nestaida.mtr4atc.fabric;
import dev.nestaida.mtr4atc.common.*; import net.minecraft.server.world.ServerWorld; import net.minecraft.util.math.*; import net.minecraft.world.chunk.WorldChunk; import java.util.*;
public final class TrackSectionRegistry {
 private static final Map<String,Map<Long,Map<BlockPos,SectionVolume>>> LOADED=new HashMap<>();
 private TrackSectionRegistry(){}
 public static void onChunkLoad(ServerWorld world,WorldChunk chunk){String dim=world.getRegistryKey().getValue().toString(); Map<BlockPos,SectionVolume> entries=new HashMap<>(); chunk.getBlockEntities().values().forEach(be->{if(be instanceof TrackSectionBlockEntity section)entries.put(be.getPos().toImmutable(),volume(dim,section));}); LOADED.computeIfAbsent(dim,k->new HashMap<>()).put(chunk.getPos().toLong(),entries);}
 public static void onChunkUnload(ServerWorld world,WorldChunk chunk){String dim=world.getRegistryKey().getValue().toString(); Map<Long,Map<BlockPos,SectionVolume>> chunks=LOADED.get(dim); if(chunks==null)return; chunks.remove(chunk.getPos().toLong()); if(chunks.isEmpty())LOADED.remove(dim);}
 public static void refresh(ServerWorld world,TrackSectionBlockEntity be){if(world==null||be==null||be.isRemoved())return; String dim=world.getRegistryKey().getValue().toString(); Map<BlockPos,SectionVolume> entries=LOADED.computeIfAbsent(dim,k->new HashMap<>()).get(new ChunkPos(be.getPos()).toLong()); if(entries!=null)entries.put(be.getPos().toImmutable(),volume(dim,be));}
 public static void remove(ServerWorld world,BlockPos pos){if(world==null)return; Map<Long,Map<BlockPos,SectionVolume>> chunks=LOADED.get(world.getRegistryKey().getValue().toString()); if(chunks==null)return; Map<BlockPos,SectionVolume> entries=chunks.get(new ChunkPos(pos).toLong()); if(entries!=null)entries.remove(pos);}
 public static List<SectionVolume> volumes(String dim){Map<Long,Map<BlockPos,SectionVolume>> chunks=LOADED.get(dim); if(chunks==null)return List.of(); List<SectionVolume> out=new ArrayList<>(); chunks.values().forEach(m->out.addAll(m.values())); return List.copyOf(out);}
 public static void clear(){LOADED.clear();}
 private static SectionVolume volume(String dim,TrackSectionBlockEntity be){BlockPos p=be.getPos(); return new SectionVolume(dim,new BlockSectionId(be.getSectionId()),p.getX(),p.getY(),p.getZ(),p.getX()+1,p.getY()+1,p.getZ()+1);}
}
