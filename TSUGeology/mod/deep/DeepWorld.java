package tsu.geology.mod;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LightEngine;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.loading.FMLPaths;
import static tsu.geology.mod.DeepModel.*;

/** Explicit opt-in; production profiles must never be inferred from installed mods. */
final class DeepWorld {
    enum Mode { EMPTY, BACKGROUND, BODIES, BOTH }
    final Mode mode;
    final Mask mask;
    final Properties contrasts=new Properties();
    final Map<String,Block[]> ores=new TreeMap<>();
    private final Map<Block,Block> natural=new IdentityHashMap<>();
    private final int abundance=Craftoria.minerals.stream().mapToInt(Mineral::abundance).sum();
    DeepModel model;
    long removed,background,bodies,callbacks;
    boolean bodies(){return mode==Mode.BODIES||mode==Mode.BOTH;}

    static DeepWorld open(MinecraftServer server){
        var root=server.getWorldPath(LevelResource.ROOT);
        var config=FMLPaths.CONFIGDIR.get().resolve("tsugeology/deep.properties");
        var stamp=root.resolve("tsugeology-deep.lock");
        if(Files.notExists(config)&&Files.notExists(stamp))return null;
        try {
            var p=new Properties();try(var in=Files.newBufferedReader(config)){p.load(in);}
            String profile=p.getProperty("profile","");
            String digest="none";Mask mask;
            if(profile.equals("craftoria-migration")){
                byte[] bytes=Files.readAllBytes(root.resolve("tsugeology-mask.txt"));
                digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
                if(!digest.equals(p.getProperty("maskSha256")))throw new IllegalArgumentException("DEEP mask SHA");
                mask=Mask.parse(new String(bytes,java.nio.charset.StandardCharsets.UTF_8).lines().toList());
                if(mask.excluded().stream().noneMatch(c->c.dimension().equals("minecraft:overworld")))throw new IllegalArgumentException("Empty migration mask");
            }else if(profile.equals("craftoria-new")&&!p.containsKey("maskSha256")){
                // Dedicated servers already saved level.dat before ServerAboutToStartEvent.
                if(Files.notExists(stamp)&&(server.getWorldData().overworldData().isInitialized()||!Files.notExists(root.resolve("region"))))
                    throw new IllegalStateException("Existing save requires migration profile");
                mask=new Mask(Set.of());
            }else throw new IllegalArgumentException("DEEP profile");
            var mode=Mode.valueOf(p.getProperty("mode","BOTH"));
            var world=new DeepWorld(mode,mask);
            String id="v1 "+profile+" "+mode+" "+digest;
            if(Files.notExists(stamp))Files.writeString(stamp,id,StandardOpenOption.CREATE_NEW);
            else if(!id.equals(Files.readString(stamp)))throw new IllegalStateException("DEEP world profile changed");
            return world;
        }catch(IOException e){throw new UncheckedIOException(e);}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
    private Block register(String id,Block rock){
        var block=BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id)).orElseThrow(()->new IllegalArgumentException("Missing ore: "+id));
        var state=block.defaultBlockState();
        if(state.isAir()||state.hasBlockEntity()||!state.getFluidState().isEmpty()||natural.put(block,rock)!=null)
            throw new IllegalArgumentException("Invalid ore: "+id);
        return block;
    }
    private DeepWorld(Mode mode,Mask mask){
        this.mode=mode;this.mask=mask;
        for(var m:Craftoria.minerals){
            Block stone=register(m.stone(),Blocks.STONE);
            // Single-form ores are recognised by all old two-slot readers, never placed into slate.
            ores.put(m.name(),new Block[]{stone,m.slate()==null?stone:register(m.slate(),Blocks.DEEPSLATE)});
            contrasts.setProperty(m.name(),m.mag()+","+m.em()+","+m.gr());
        }
        natural.put(Blocks.RAW_IRON_BLOCK,Blocks.TUFF);natural.put(Blocks.RAW_COPPER_BLOCK,Blocks.GRANITE);
    }
    void start(ServerLevel l){
        var source=l.getChunkSource();
        if(!(source.getGenerator() instanceof NoiseBasedChunkGenerator noise))throw new IllegalStateException("DEEP requires noise");
        model=new DeepModel(l.getSeed(),l.getMinBuildHeight(),l.dimension().location().toString(),mask,Craftoria.families,
            (x,z)->noise.getBaseHeight(x,z,Heightmap.Types.OCEAN_FLOOR_WG,l,source.randomState())-1);
    }
    // Experimental final-output adapter: only the pinned palette, only a new FULL Overworld chunk.
    // Includes template blocks and noise veins; counts output, not feature attempts.
    long populate(LevelChunk c){
        var pos=c.getPos();if(!model.allowed(pos.x,pos.z))return 0;
        int x0=pos.getMinBlockX(),z0=pos.getMinBlockZ();var at=new BlockPos.MutableBlockPos();
        for(int i=0;i<c.getSectionsCount();i++){
            var section=c.getSection(i);if(!section.maybeHas(s->natural.containsKey(s.getBlock())))continue;
            int y0=c.getSectionYFromSectionIndex(i)*16;
            for(int j=0;j<4096;j++){
                int x=j&15,z=j>>4&15,y=j>>8;var state=section.getBlockState(x,y,z);
                var rock=natural.get(state.getBlock());if(rock==null||state.hasBlockEntity()||!state.getFluidState().isEmpty())continue;
                replace(c,at.set(x0+x,y0+y,z0+z),state,rock.defaultBlockState());removed++;
            }
        }
        long before=bodies+background;
        if(bodies())for(var site:model.query(x0,z0,x0+16,z0+16)){
            var lens=model.lens(site);
            for(int x=x0;x<x0+16;x++)for(int z=z0;z<z0+16;z++){
                var b=lens.body(x,z);
                for(int y=b.bottom();y<=b.top();y++){
                    var m=lens.ore(x,y,z);if(m!=null&&place(c,at.set(x,y,z),m))bodies++;
                }
            }
        }
        if(mode==Mode.BACKGROUND||mode==Mode.BOTH){
            var rng=new SplittableRandom(model.seed^pos.toLong()^0x5c28bf691a9027e3L);
            // 14 small clumps of 8 attempts; actual recovery measured separately.
            for(int i=0;i<14;i++){
                int k=rng.nextInt(abundance);Mineral m=null;
                for(var candidate:Craftoria.minerals)if((k-=candidate.abundance())<0){m=candidate;break;}
                int x=x0+rng.nextInt(15),z=z0+rng.nextInt(15),y=rng.nextInt(m.slate()==null?8:-57,58);
                for(int j=0;j<8;j++)if(place(c,at.set(x+(j&1),y+(j>>1&1),z+(j>>2)),m))background++;
            }
        }
        return bodies+background-before;
    }
    private boolean place(LevelChunk c,BlockPos pos,Mineral m){
        var old=c.getBlockState(pos);
        if(old.isAir()||old.is(Blocks.BEDROCK)||old.hasBlockEntity()||!old.getFluidState().isEmpty()||natural.containsKey(old.getBlock()))return false;
        boolean slate=old.is(BlockTags.DEEPSLATE_ORE_REPLACEABLES);
        if(slate?m.slate()==null:!old.is(BlockTags.STONE_ORE_REPLACEABLES))return false;
        replace(c,pos,old,ores.get(m.name())[slate?1:0].defaultBlockState());return true;
    }
    private static boolean inert(LevelChunk c,BlockPos pos,BlockState s){
        return !s.isAir()&&!s.hasBlockEntity()&&!s.isRandomlyTicking()&&s.getFluidState().isEmpty()
            &&s.blocksMotion()&&!s.is(BlockTags.LEAVES)&&s.isSolidRender(c,pos)&&!s.hasDynamicLightEmission();
    }
    private void replace(LevelChunk c,BlockPos pos,BlockState old,BlockState next){
        // Only during generation. Section counts are updated by the section setter. All four
        // heightmap predicates, opacity and light stay equal; avoid level callbacks loading neighbours.
        if(inert(c,pos,old)&&inert(c,pos,next)&&!LightEngine.hasDifferentLightProperties(c,pos,old,next)){
            int y=pos.getY();
            c.getSection(c.getSectionIndex(y)).setBlockState(pos.getX()&15,y&15,pos.getZ()&15,next);
            c.setUnsaved(true);
        }else{
            callbacks++;c.setBlockState(pos.immutable(),next,false);
        }
    }
}
