package tsu.geology.mod;

import tsu.geology.*;
import tsu.geology.Region.Deposit;
import net.minecraft.commands.Commands;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.registries.DeferredRegister;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import static java.nio.charset.StandardCharsets.UTF_8;

@Mod("tsugeology")
public final class TSUGeology {
    private static final String ID="tsugeology";
    private final Map<String,Block[]> ores=new TreeMap<>();
    private final Queue<LevelChunk> early=new ConcurrentLinkedQueue<>();
    private WorldPlan plan;
    private DeepWorld deep;
    private final Map<net.minecraft.server.level.ServerPlayer,DeepSheet> sheets=new LinkedHashMap<>();
    private void tickMaps(){
        if(sheets.isEmpty())return;
        var player=sheets.keySet().iterator().next();var job=sheets.remove(player);
        if(player.hasDisconnected()||!survey.allowed(player))return;
        long end=System.nanoTime()+2_000_000;
        do {
            if(job.step()){
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,job.finish());return;
            }
        }while(System.nanoTime()<end);
        sheets.put(player,job);
    }
    private java.util.function.Supplier<WorldPlan> mapCopy;
    private final Map<net.minecraft.world.entity.player.Player,Long> requests=new java.util.WeakHashMap<>();
    static volatile net.neoforged.neoforge.network.handling.IPayloadHandler<MapSheet> receiver=(sheet,ctx)->{};

    static volatile net.neoforged.neoforge.network.handling.IPayloadHandler<Probe> onProbe=(p,c)->{};
    private final Survey survey=new Survey();
    private final FieldSearch field=new FieldSearch();
    static java.util.function.Supplier<Item> gp;
    private void network(net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent event){
        var r=event.registrar("17").executesOn(net.neoforged.neoforge.network.registration.HandlerThread.MAIN);
        StationNet.network(r);QuarryMenu.network(r);
        r.playToClient(Signal.TYPE,Signal.CODEC,(s,c)->FieldSearch.receiver.handle(s,c));
        r.playToServer(Signal.Control.TYPE,Signal.Control.CODEC,(s,c)->field.control(c.player(),s.action()));
        r.playToClient(Probe.TYPE,Probe.CODEC,(p,c)->onProbe.handle(p,c));
        r.playToClient(MapSheet.TYPE,MapSheet.CODEC,(sheet,ctx)->receiver.handle(sheet,ctx));
        r.playToServer(MapSheet.View.TYPE,MapSheet.View.CODEC,(view,ctx)->{
            var player=ctx.player();long now=System.nanoTime();
            Long last=requests.get(player);
            if(!survey.allowed(player)||(mapCopy==null&&GS.deep==null) || last!=null && now-last<200_000_000L)return;
            requests.put(player,now);
            if(GS.deep!=null&&player instanceof net.minecraft.server.level.ServerPlayer p){
                var job=sheets.get(p);
                if(job==null||!job.view.equals(view))sheets.put(p,new DeepSheet(GS.deep,view));
                return;
            }
            ctx.reply(MapSheet.sample(mapCopy.get(),view));
        });
    }
    private final Map<Long,Integer> cutLevels=new HashMap<>();
    private final java.util.function.Supplier<Item> hammer;
    private int keep;
    private final Set<Block> extraSoil=new HashSet<>();
    private long nanos, chunks, placed, peak, nested;
    private int depth;
    // Only opaque, inert vanilla cubes: equal heightmap predicates, no fluid/light/BE changes.
    private static final Set<Block> ROCK=Set.of(Blocks.STONE,Blocks.DEEPSLATE,Blocks.TUFF,Blocks.GRANITE,
            Blocks.ANDESITE,Blocks.DIORITE,Blocks.DIRT,Blocks.GRASS_BLOCK,Blocks.SAND,Blocks.GRAVEL);
    private static final Set<Block> BACKGROUND=Set.of(Blocks.IRON_ORE,Blocks.DEEPSLATE_IRON_ORE,Blocks.COPPER_ORE,
            Blocks.DEEPSLATE_COPPER_ORE,Blocks.COAL_ORE,Blocks.DEEPSLATE_COAL_ORE);
    public TSUGeology(IEventBus bus) {
        try{var debug=props("debug");FieldTrace.configure(debug);QuarryTrace.configure(debug);}
        catch(IOException|IllegalArgumentException ex){
            org.slf4j.LoggerFactory.getLogger(ID).warn("Cannot read debug.properties; diagnostics disabled",ex);
        }
        bus.addListener(this::network);
        var items=DeferredRegister.createItems(ID);
        hammer=items.register("hammer",()->new Item(new Item.Properties().stacksTo(1)){
            @Override public InteractionResult useOn(UseOnContext ctx) {
                var player=ctx.getPlayer();
                if(player!=null && ctx.getLevel() instanceof ServerLevel level) {
                    var found=new TreeMap<String,Integer>();int missed=0;
                    var sample=survey.begin(player,ctx.getClickedPos(),ores,plan);
                    for(BlockPos b:BlockPos.betweenClosed(ctx.getClickedPos().offset(-Probe.R,-Probe.R,-Probe.R),ctx.getClickedPos().offset(Probe.R,Probe.R,Probe.R))) {
                        if(!level.hasChunkAt(b)){missed++;continue;}
                        var state=level.getBlockState(b);
                        if(sample!=null)sample.record(b,state);
                        Block block=state.getBlock();
                        ores.forEach((id,pair)->{if(block==pair[0] || block==pair[1])found.merge(id,1,Integer::sum);});
                    }
                    StringJoiner text=new StringJoiner(", ");
                    found.forEach((id,n)->text.add(id+": "+(n<5?"следы":n<40?"мало":n<200?"заметно":"много")));
                    player.displayClientMessage(Component.literal("Проба ±"+Probe.R+": "+(found.isEmpty()?"нет признаков":text)+(missed>0?" (неполная)":"")),false);
                    player.getCooldowns().addCooldown(this,12);
                }
                return InteractionResult.sidedSuccess(ctx.getLevel().isClientSide);
            }
        });
        gp=items.register("gp1",()->new GpItem());
        var guide=items.register("field_guide",()->new Item(new Item.Properties().stacksTo(1)){
            @Override public net.minecraft.world.InteractionResultHolder<net.minecraft.world.item.ItemStack> use(Level l,net.minecraft.world.entity.player.Player p,net.minecraft.world.InteractionHand hand){
                if(l.isClientSide)FieldGuide.open.run();
                return net.minecraft.world.InteractionResultHolder.sidedSuccess(p.getItemInHand(hand),l.isClientSide);
            }
        });
        GS.register(bus,items);Rig.register(bus,items,ores);Quarry.register(bus,items);
        FieldMachine.register(items);
        bus.addListener((net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent e)->{
            if(e.getTabKey().location().equals(ResourceLocation.withDefaultNamespace("tools_and_utilities"))){
                e.accept(guide.get());e.accept(hammer.get());e.accept(gp.get());
                FieldMachine.items.forEach(part->e.accept(part.get()));
                e.accept(Rig.rod.get());e.accept(Rig.empty.get());e.accept(Rig.bit.get());e.accept(Quarry.base.get());e.accept(Quarry.excavator.get());e.accept(Quarry.rotary.get());
                for(var head:WorkHead.values())e.accept(head.item.get());
            }
        });
        items.register(bus);
        bus.addListener((net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent e)->e.registerItem(
            net.neoforged.neoforge.capabilities.Capabilities.EnergyStorage.ITEM,(stack,ctx)->new GpItem.Battery(stack),gp.get()));
        NeoForge.EVENT_BUS.addListener((ServerAboutToStartEvent e)->{
            GS.tuning=FieldTuning.load(net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("tsugeology/survey.properties"));
            deep=DeepWorld.open(e.getServer());FeatureGate.configure(e.getServer(),deep);
        });
        NeoForge.EVENT_BUS.addListener(this::started);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.tick.ServerTickEvent.Post e)->{survey.tick(e.getServer());field.tick(e.getServer());tickMaps();if(GS.kernel!=null)GS.kernel.tick(GS.tuning.micros());});
        NeoForge.EVENT_BUS.addListener(this::load);
        NeoForge.EVENT_BUS.addListener(this::commands);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e)->{FeatureGate.configure(e.getServer(),null);deep=GS.deep=null;GS.kernel=null;GS.tuning=null;sheets.clear();plan=null;mapCopy=null;GS.plan=null;GS.profile=null;StationNet.polls.clear();StationNet.last.clear();survey.clear();field.clear();requests.clear();cutLevels.clear();ores.clear();extraSoil.clear();early.clear();chunks=placed=nanos=peak=nested=0;});
    }
    static class Anchor extends SavedData {
        final int x,z;
        Anchor(int x,int z){this.x=x;this.z=z;setDirty();}
        public CompoundTag save(CompoundTag tag,HolderLookup.Provider provider){tag.putInt("x",x);tag.putInt("z",z);return tag;}
    }
    private static Reader file(String name)throws IOException {
        Path dir=FMLPaths.CONFIGDIR.get().resolve(ID);Files.createDirectories(dir);
        Path path=dir.resolve(name+".properties");
        if(!Files.exists(path))try(var in=TSUGeology.class.getResourceAsStream("/profiles/playable/"+path.getFileName())){Files.copy(in,path);}
        return Files.newBufferedReader(path,UTF_8);
    }
    private static Properties props(String name)throws IOException {
        Properties p=new Properties();try(var in=file(name)){p.load(in);}return p;
    }
    private void started(ServerStartedEvent event) {
        var level=event.getServer().overworld();BlockPos pos=level.getSharedSpawnPos();
        if(deep!=null){
            deep.start(level);GS.kernel=new FieldKernel(deep.model,deep.bodies());ores.putAll(deep.ores);GS.profile=deep.contrasts;field.configure(ores,GS.profile);GS.deep=deep;
            LevelChunk pending;while((pending=early.poll())!=null)generate(level,pending);
            System.out.println("[TSUGeology] "+report());return;
        }
        var anchor=level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(()->new Anchor(pos.getX(),pos.getZ()),
                (tag,provider)->new Anchor(tag.getInt("x"),tag.getInt("z"))),ID+"_origin");
        try(var in=file("region")) {
            var cfg=RegionConfig.load(in);var blocks=props("blocks");
            keep=Integer.parseInt(blocks.getProperty("background.keep","100"));
            if(keep<0 || keep>100)throw new IllegalArgumentException("background.keep");
            for(String name:blocks.getProperty("starter.extraSoil", "").split(",")) {
                if(!name.isBlank())BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(name.trim())).ifPresent(extraSoil::add);
            }
            String mode=blocks.getProperty("preset");var preset=WorldPlan.Preset.read(props("transport"),mode,mode);
            var ids=new TreeSet<String>();cfg.families().values().forEach(f->ids.addAll(f.ores().ids()));
            if(preset.rules().radius()>0 || preset.rules().starter().chance()>0)ids.addAll(preset.rules().ores());
            for(String id:ids) {
                String[] pair=blocks.getProperty("ore."+id,"").split(",");
                if(pair.length!=2)throw new IllegalArgumentException("Missing ore pair: "+id);
                Block[] result=new Block[2];
                for(int i=0;i<2;i++) {
                    var key=ResourceLocation.parse(pair[i].trim());
                    result[i]=BuiltInRegistries.BLOCK.getOptional(key).orElseThrow(()->new IllegalArgumentException("Missing ore: "+key));
                    var state=result[i].defaultBlockState();
                    if(state.isAir() || state.hasBlockEntity() || !state.getFluidState().isEmpty())throw new IllegalArgumentException("Invalid ore: "+key);
                }
                ores.put(id,result);
            }
            var gen=level.getChunkSource().getGenerator();var random=level.getChunkSource().randomState();
            plan=new WorldPlan(cfg,level.getSeed(),preset,anchor.x,anchor.z,(x,z)->{
                int height=gen.getBaseHeight(x,z,Heightmap.Types.OCEAN_FLOOR_WG,level,random);
                if(height<=level.getSeaLevel()+1)return false;
                return Math.abs(gen.getBaseHeight(x+9,z,Heightmap.Types.OCEAN_FLOOR_WG,level,random)-height)<=2;
            });
            // Separate short-lived Region cache: distant map requests cannot grow the generator cache.
            GS.profile=props("exploration");field.configure(ores,GS.profile);
            GS.plan=mapCopy=()->plan.mapCopy(cfg);
        } catch(IOException ex){throw new UncheckedIOException(ex);}
        LevelChunk pending;while((pending=early.poll())!=null)generate(level,pending);
        System.out.println("[TSUGeology] "+report());
    }
    private void load(ChunkEvent.Load event) {
        if(!event.isNewChunk() || !(event.getChunk() instanceof LevelChunk c) || !(c.getLevel() instanceof ServerLevel l)
                || l.dimension()!=Level.OVERWORLD)return;
        if(plan==null&&GS.deep==null)early.add(c);else generate(l,c);
    }
    private static boolean host(BlockState s){return s.is(BlockTags.STONE_ORE_REPLACEABLES)||s.is(BlockTags.DEEPSLATE_ORE_REPLACEABLES);}
    private boolean soil(BlockState s){
        return !s.isAir() && !s.is(Blocks.BEDROCK) && !s.hasBlockEntity() && s.getFluidState().isEmpty()
                && (s.is(BlockTags.DIRT)||s.is(Blocks.GRAVEL)||s.is(BlockTags.SAND)||extraSoil.contains(s.getBlock()));
    }
    private void generate(ServerLevel l,LevelChunk c) {
        // A mod callback may load another chunk synchronously. Count wall time only once.
        long start=System.nanoTime();
        if(depth++>0)nested++;
        try {if(deep!=null)placed+=deep.populate(c);else populate(l,c);chunks++;}
        finally {
            if(--depth==0){long dt=System.nanoTime()-start;nanos+=dt;peak=Math.max(peak,dt);}
        }
    }
    private void populate(ServerLevel l,LevelChunk c) {
        var cp=c.getPos();int x0=cp.getMinBlockX(),z0=cp.getMinBlockZ();
        if(keep<100) {
            var rng=new SplittableRandom(cp.toLong()^l.getSeed());
            for(int i=0;i<c.getSectionsCount();i++) {
                var sec=c.getSection(i);if(!sec.maybeHas(s->BACKGROUND.contains(s.getBlock())))continue;
                for(int n=0;n<4096;n++) {
                    int x=n&15,z=(n>>4)&15,y=n>>8;var s=sec.getBlockState(x,y,z);
                    if(BACKGROUND.contains(s.getBlock()) && rng.nextInt(100)>=keep) {
                        boolean deep=s.is(Blocks.DEEPSLATE_IRON_ORE)||s.is(Blocks.DEEPSLATE_COPPER_ORE)||s.is(Blocks.DEEPSLATE_COAL_ORE);
                        sec.setBlockState(x,y,z,(deep?Blocks.DEEPSLATE:Blocks.STONE).defaultBlockState());
                        c.setUnsaved(true);
                    }
                }
            }
        }
        int pad=WorldPlan.MAX_SIDE/2;
        for(var p:plan.query(x0-pad,z0-pad,x0+16+pad,z0+16+pad)) {
            boolean starter=Starter.is(p);
            p.generate(cp.x,cp.z,(x,z)->new Geology.Column(){
                final BlockPos.MutableBlockPos at=new BlockPos.MutableBlockPos();
                final int top=surfaceY(),bottom=floorY();
                int floorY(){int y=l.getMinBuildHeight();while(y<l.getMinBuildHeight()+6 && c.getBlockState(at.set(x,y,z)).is(Blocks.BEDROCK))y++;return y;}
                int surfaceY(){int y=c.getHeight(Heightmap.Types.OCEAN_FLOOR,x&15,z&15);
                    while(y>l.getMinBuildHeight()) {var s=c.getBlockState(at.set(x,y,z));if(host(s)||soil(s))break;y--;}return y;}
                public int surface(){return top;}
                public int floor(){return bottom;}
                public boolean replaceable(int y){var s=c.getBlockState(at.set(x,y,z));return host(s)||starter&&soil(s);}
            },(x,y,z,i)->{
                var at=new BlockPos(x,y,z);var old=c.getBlockState(at);
                Block ore=ores.get(p.family().ores().ids().get(i))[old.is(BlockTags.DEEPSLATE_ORE_REPLACEABLES)?1:0];
                if(ROCK.contains(old.getBlock()) && BACKGROUND.contains(ore)) {
                    c.getSection(c.getSectionIndex(y)).setBlockState(x&15,y&15,z&15,ore.defaultBlockState());
                    c.setUnsaved(true);
                } else c.setBlockState(at,ore.defaultBlockState(),false);
                placed++;
            });
            if(Starter.quarry(p)&&p.x()+11>=x0&&p.x()-11<x0+16&&p.z()+11>=z0&&p.z()-11<z0+16)
                excavate(l,c,p);
        }
    }
    private void excavate(ServerLevel level,LevelChunk chunk,Deposit d) {
        var source=level.getChunkSource();
        int base=cutLevels.computeIfAbsent(ChunkPos.asLong(d.x(),d.z()),key->source.getGenerator().getBaseHeight(
                d.x(),d.z(),Heightmap.Types.OCEAN_FLOOR_WG,level,source.randomState())-1);
        if(base<=level.getSeaLevel())return;
        int x0=chunk.getPos().getMinBlockX(),z0=chunk.getPos().getMinBlockZ();
        var at=new BlockPos.MutableBlockPos();
        for(int x=x0;x<x0+16;x++)for(int z=z0;z<z0+16;z++) {
            int depth=Starter.cut(x-d.x(),z-d.z(),d.seed());if(depth==0)continue;
            int top=chunk.getHeight(Heightmap.Types.WORLD_SURFACE,x&15,z&15);
            int floor=base-depth;
            if(top<=floor||top>base+12)continue;
            // Never open a water column, cut a trunk, a structure or a block entity.
            boolean safe=true;
            for(int y=top;y>=floor;y--) {
                var s=chunk.getBlockState(at.set(x,y,z));
                if(!s.getFluidState().isEmpty()||s.hasBlockEntity()||!(ROCK.contains(s.getBlock())||soil(s)||BACKGROUND.contains(s.getBlock())
                        ||s.is(net.neoforged.neoforge.common.Tags.Blocks.ORES)||s.is(BlockTags.FLOWERS)
                        ||s.getBlock() instanceof BushBlock||s.is(BlockTags.LEAVES)||s.isAir()||s.is(Blocks.SNOW))){safe=false;break;}
            }
            if(safe)for(int y=top;y>floor;y--)chunk.setBlockState(at.set(x,y,z),Blocks.AIR.defaultBlockState(),false);
        }
    }
    private String report(){
        if(GS.deep!=null)return "DEEP "+deep.mode+" chunks="+chunks+" skipped="+FeatureGate.skipped()+" callbacks="+deep.callbacks+" removed="+deep.removed+" bodies="+deep.bodies+" background="+deep.background;
        if(plan==null)return "not ready";
        var text=new StringBuilder("origin="+plan.sx+","+plan.sz+" chunks="+chunks+" placed="+placed+" ms="+nanos/1000000);
        for(var p:plan.starters)text.append(" ").append(p.family().ores().ids().getFirst()).append("@").append(p.x()).append(",").append(p.z());
        return text.toString();
    }
    private void commands(RegisterCommandsEvent e) {
        e.getDispatcher().register(Commands.literal("tsugeo").requires(s->s.hasPermission(2))
            .executes(ctx->{ctx.getSource().sendSuccess(()->Component.literal(report()),false);return 1;})
            .then(Commands.literal("debug").executes(ctx->survey.toggle(ctx.getSource().getPlayerOrException())))
            .then(Commands.literal("hammer").executes(ctx->{
                var source=ctx.getSource();
                var player=source.getPlayerOrException();
                if(!player.addItem(hammer.get().getDefaultInstance())) {
                    source.sendFailure(Component.literal("Освободи слот в инвентаре для геологического молотка"));
                    return 0;
                }
                source.sendSuccess(()->Component.literal("Геологический молоток: ПКМ по блоку — взять пробу"),false);
                return 1;
            }))
            .then(Commands.literal("stats").executes(ctx->{
                var stats=new CompoundTag();
                stats.putString("report",report());
                stats.putLong("nested",nested);stats.putLong("peak",peak);
                stats.putLong("chunks",chunks);stats.putLong("placed",placed);stats.putLong("nanos",nanos);
                ctx.getSource().getServer().getCommandStorage().set(ResourceLocation.fromNamespaceAndPath(ID,"stats"),stats);
                ctx.getSource().sendSuccess(()->Component.literal(report()),false);return 1;}))
            .then(Commands.literal("nearest").executes(ctx->{
                var pos=BlockPos.containing(ctx.getSource().getPosition());int x=pos.getX(),z=pos.getZ();
                if(GS.deep!=null){
                    ctx.getSource().sendSuccess(()->Component.literal("DEEP: см. инженерную карту с учётом маски"),false);return 0;
                }
                var found=plan.query(x-4000,z-4000,x+4000,z+4000).stream().filter(p->!Starter.is(p))
                        .min(Comparator.comparingDouble(p->Math.hypot(p.x()-x,p.z()-z)));
                ctx.getSource().sendSuccess(()->Component.literal(found.map(p->p.family().name()+" "+p.x()+" "+p.z()+" "+p.family().width()+"x"+p.family().length()).orElse("none")),false);return 1;}))
            .then(Commands.literal("check").then(Commands.argument("x",IntegerArgumentType.integer(-29999000,29999000))
            .then(Commands.argument("z",IntegerArgumentType.integer(-29999000,29999000)).executes(ctx->{
                int x=IntegerArgumentType.getInteger(ctx,"x"),z=IntegerArgumentType.getInteger(ctx,"z");
                var l=ctx.getSource().getServer().overworld();var c=l.getChunk(x>>4,z>>4);
                StringBuilder msg=new StringBuilder("column "+x+","+z);int count=0;
                for(int y=l.getMaxBuildHeight()-1;y>=l.getMinBuildHeight();y--) {
                    var at=new BlockPos(x,y,z);var b=c.getBlockState(at).getBlock();
                    if(ores.values().stream().anyMatch(a->b==a[0]||b==a[1])) {
                        if(count++==0)msg.append(" top=").append(y).append(" ").append(b);
                    }
                }
                msg.append(" count=").append(count);ctx.getSource().sendSuccess(()->Component.literal(msg.toString()),false);return count;
            })))));
    }
}
