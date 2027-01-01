package su.tactics.tsupollution.observe;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Optional;
import net.minecraft.commands.Commands;
import net.minecraft.commands.CommandSourceStack;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import su.tactics.tsupollution.api.PollutionAPI;
import net.neoforged.neoforge.network.PacketDistributor;
import su.tactics.tsupollution.Ecology;
import su.tactics.tsupollution.Depletion;
import su.tactics.tsupollution.Pollution;

/** No client linkage. All state belongs to the ServerLevel that owns the machine. */
@Mod("tsupollution")
public final class Observe {
    private static final String STORE="tsupollution_observe";
    private static final ModConfigSpec.Builder CONFIG=new ModConfigSpec.Builder();
    private static final ModConfigSpec.DoubleValue MULTIPLIER=CONFIG.defineInRange("globalEmissionMultiplier",1.,0.,1000.);
    static final ModConfigSpec.DoubleValue LOCAL_PERCENT=CONFIG
            .comment("Percentage released at the source when ventilation has an outlet or leak. 0 = full capture.")
            .defineInRange("ventilationLocalPercent",1.,0.,100.);
    private static final ModConfigSpec.BooleanValue REPORT=CONFIG.define("logMinuteStats",true);
    private static final ModConfigSpec.BooleanValue DETAILS=CONFIG.define("surveyEnabled",true);
    private static final ModConfigSpec.DoubleValue WIND_X=CONFIG.defineInRange("windEast",0.,-.1,.1);
    private static final ModConfigSpec.DoubleValue WIND_Z=CONFIG.defineInRange("windSouth",0.,-.1,.1);
    private static final ModConfigSpec.DoubleValue WASHOUT=CONFIG.defineInRange("rainLossPerSecond",.001,0.,1.);
    private static final ModConfigSpec.DoubleValue HALF=CONFIG.defineInRange("halfLifeSeconds",600.,1.,86400.);
    // Leave room for both wind axes at their maximum on a two-second step.
    private static final ModConfigSpec.DoubleValue DIFF=CONFIG.defineInRange("diffusionPerSecond",.02,0.,.075);
    private static final ModConfigSpec.DoubleValue LIMIT=CONFIG.defineInRange("spreadThreshold",15.,0.,1e9);
    private static final ModConfigSpec.BooleanValue DOSE=CONFIG.define("absorptionDamageEnabled",true);
    static final ModConfigSpec SERVER=CONFIG.build();
    public Observe(IEventBus bus,ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER,SERVER);
        bus.addListener(Cloud::register);
        bus.addListener(LandFrame::register);
        Generator.register(bus);
        AirDisplay.register(bus,container);
        if(net.neoforged.fml.ModList.get().isLoaded("adchimneys"))Vents.install();
        NeoForge.EVENT_BUS.addListener(Observe::tick);
        NeoForge.EVENT_BUS.addListener(Observe::commands);
        NeoForge.EVENT_BUS.addListener(FuelRules::register);
    }
    public static final class State extends SavedData {
        private final Pollution field;
        private final Meter meter=new Meter();
        private final Ecology ecology;
        private final Survey survey;
        private boolean touched;
        private Pollution.Requests lastRequests;
        public Optional<PollutionAPI.Receipt> receipt(int x,int z,net.minecraft.resources.ResourceLocation id){
            if(lastRequests==null)return Optional.empty();
            var value=lastRequests.receipt(x,z,id.toString());
            return value.isEmpty()?Optional.empty():Optional.of(new PollutionAPI.Receipt(field.publishedAt(),value.getAsDouble()));
        }
        private Vents vents=new Vents(new int[0]);
        public java.util.List<su.tactics.tsupollution.api.PollutionAPI.Exhaust> exhausts(ServerLevel level,int cx,int cz) {
            return vents.exhausts(level,cx,cz,Math.max(0,field.elapsed()-1));
        }
        private final Depletion damage;
        private State(Pollution field) {this(field,new Depletion());}
        private State(Pollution field,Depletion damage) {
            this.field=field;this.damage=damage;field.depletion(damage);
            ecology=new Ecology(field,Survey.ObserveRates.RATES,12000,1);
            survey=DETAILS.get()?new Survey(field.elapsed()):null;
            field.observe(survey);
        }
        public Pollution field(){return field;}
        public Meter meter(){return meter;}
        public double damageAt(int x,int z){return damage.damage(x,z,field.elapsed());}
        private static State load(CompoundTag tag,String dim) {
            try {
                var p=Pollution.restore(tag.getByteArray("field"));
                if(!dim.equals(p.dimension()))throw new IOException("dimension mismatch");
                var s=new State(p,tag.contains("damage1") ? Depletion.restore(tag.getByteArray("damage1"),p.elapsed()) : new Depletion());
                s.meter.restore(tag.getLongArray("meter1"),tag.getString("last"));
                if(tag.contains("consumed1"))s.meter.restoreConsumed(tag.getLongArray("consumed1"));
                if(tag.contains("admin1"))s.meter.restoreAdmin(tag.getLongArray("admin1"));
                if(tag.contains("generator1"))s.meter.restoreGenerator(tag.getLongArray("generator1"));
                if(tag.contains("vent1"))s.vents=new Vents(tag.getIntArray("vent1"));
                s.touched=true;
                return s;
            } catch(IOException e) {throw new UncheckedIOException(e);}
        }
        @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider lookup) {
            try {tag.putByteArray("field",field.snapshot());tag.putByteArray("damage1",damage.snapshot());}
            catch(IOException e){throw new UncheckedIOException(e);}
            tag.putIntArray("vent1",vents.snapshot());
            tag.putLongArray("consumed1",meter.consumedSnapshot());
            tag.putLongArray("admin1",meter.adminSnapshot());
            tag.putLongArray("generator1",meter.generatorSnapshot());
            tag.putLongArray("meter1",meter.snapshot());tag.putString("last",meter.last());
            return tag;
        }
    }
    public static State state(ServerLevel level) {
        String dim=level.dimension().location().toString();
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(()->new State(new Pollution(dim)),
                (tag,lookup)->State.load(tag,dim)),STORE);
    }
    static void emit(ServerLevel level,BlockPos pos,Meter.Source source,double raw,long units,Object machine,Object recipe) {
        var s=state(level);
        s.field.multiplier(MULTIPLIER.get());
        var exits=s.vents.route(level,pos,s.field.elapsed());
        Release.apply(s.field,s.ecology,s.meter,s.survey,level,s.vents,exits,LOCAL_PERCENT.get(),pos,source,raw,units,machine,recipe);
        s.touched=true;s.setDirty();
    }
    private static Optional<Ecology.Cover> cover(ServerLevel level,int cx,int cz) {
        var chunk=level.getChunkSource().getChunkNow(cx,cz);
        if(chunk==null)return Optional.empty();
        var pos=new BlockPos.MutableBlockPos();
        int water=0,ground=0,canopy=0;
        for(int x=0;x<16;x++)for(int z=0;z<16;z++) {
            int y=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING,x,z);
            pos.set((cx<<4)+x,y,(cz<<4)+z);
            var top=chunk.getBlockState(pos);
            if(top.is(BlockTags.LEAVES))canopy++;
            y=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z);
            var block=chunk.getBlockState(pos.setY(y));
            if(block.getFluidState().is(FluidTags.WATER))water++;
            else if(block.is(BlockTags.DIRT) || block.is(BlockTags.SAND) || block.is(Blocks.STONE)
                    || block.is(BlockTags.LOGS) || block.is(Blocks.GRAVEL) || block.is(Blocks.SNOW_BLOCK))ground++;
        }
        return Optional.of(new Ecology.Cover(water,ground,256-water-ground,canopy,level.dimensionType().hasSkyLight()?1:0));
    }
    private static void tick(LevelTickEvent.Post event) {
        if(!(event.getLevel() instanceof ServerLevel level) || !level.tickRateManager().runsNormally())return;
        var s=state(level);
        Pollution p=s.field;
        if(!s.touched && level.players().isEmpty())return;
        if(s.touched) s.ecology.offerFrontier();
        s.ecology.refresh((x,z)->{
            var sample=cover(level,x,z);
            if(s.survey!=null && sample.isPresent()) s.survey.cover(x,z,sample.get());
            return sample;
        });
        Pollution.Requests requests=null;
        if(p.transferDue()) {
            p.transport(HALF.get(),DIFF.get(),LIMIT.get());
            s.damage.absorptionDamage(DOSE.get());
            boolean raining=level.isRaining();
            double rate=raining?WASHOUT.get():0;
            p.weather(new Pollution.Weather(WIND_X.get(),WIND_Z.get(),rate));
            if(s.survey!=null) s.survey.weather(raining,rate);
            var batch=new Pollution.Requests();
            PollutionAPI.DemandEvent.dispatch(level,p.elapsed()+1,(cx,cz,id,ratePerMinute)->
                    level.getChunkSource().getChunkNow(cx,cz)!=null && batch.add(cx,cz,id.toString(),ratePerMinute));
            requests=batch;
        }
        long start=System.nanoTime();
        var balance=p.tick(requests);
        if(s.touched)s.setDirty();
        if(balance==null)return;
        s.lastRequests=requests;
        s.meter.step(p,balance,System.nanoTime()-start);
        for(var player:level.players()) {
            var packet=Cloud.around(p,player.getBlockX()>>4,player.getBlockZ()>>4);
            PacketDistributor.sendToPlayer(player,packet);
            s.meter.sent(packet.payloadBytes());
        }
        if(p.elapsed()%Meter.PERIOD==0) {
            String summary=s.meter.closeMinute(p);
            if(REPORT.get() && s.touched)LogUtils.getLogger().info("TSUP_STATS dim={} {}",p.dimension(),summary);
            if(s.survey!=null) {
                String details=s.survey.close(p);
                if(REPORT.get() && s.touched) LogUtils.getLogger().info("TSUP_SURVEY dim={} {}",p.dimension(),details);
            }
        }
    }
    private static int adjust(CommandSourceStack src,double add,int radius) {
        var s=state(src.getLevel());
        var pos=BlockPos.containing(src.getPosition());
        int x=pos.getX()>>4,z=pos.getZ()>>4;
        double removed;
        if(add>0) {
            s.field.addAir(x,z,add);
            s.ecology.request(x,z);
            removed=0;
        } else removed=radius<0?s.field.clearAllAir():s.field.clearAir(x,z,radius);
        if(add>0 || removed>0) {
            s.meter.adjust(add,removed);
            s.touched=true;s.setDirty();
        }
        String message="TSUP "+s.field.dimension()+(add>0?" +"+add:" снято: "+removed)
                +"; воздух: "+s.field.total()+"; ожидает: "+s.field.pending();
        src.sendSuccess(()->Component.literal(message),false);
        return 1;
    }
    private static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("tsupollution").requires(src->src.hasPermission(2))
            .then(Commands.literal("add").then(Commands.argument("dose",DoubleArgumentType.doubleArg(Double.MIN_VALUE,Float.MAX_VALUE))
                    .executes(ctx->adjust(ctx.getSource(),DoubleArgumentType.getDouble(ctx,"dose"),0))))
            .then(Commands.literal("clear").executes(ctx->adjust(ctx.getSource(),0,0))
                    .then(Commands.literal("all").executes(ctx->adjust(ctx.getSource(),0,-1)))
                    .then(Commands.argument("radius",IntegerArgumentType.integer(0))
                            .executes(ctx->adjust(ctx.getSource(),0,IntegerArgumentType.getInteger(ctx,"radius")))))
            .then(Commands.literal("survey").executes(ctx->{
                var survey=state(ctx.getSource().getLevel()).survey;
                String details=survey==null?"disabled":survey.last().replace("raw_PE=","ПЭ=");
                ctx.getSource().sendSuccess(()->Component.literal("TSUP survey: "+details),false);
                return 1;
            }))
            .then(Commands.literal("stats").executes(ctx->{
                State s=state(ctx.getSource().getLevel());
                ctx.getSource().sendSuccess(()->Component.literal("TSUP last: "+s.meter.last()),false);
                ctx.getSource().sendSuccess(()->Component.literal("TSUP total: "+s.meter.total(s.field)),false);
                return 1;
            })));
    }
}
