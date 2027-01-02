package tsu.geology.mod;

import java.util.*;
import java.util.function.Supplier;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.registries.DeferredRegister;
import tsu.geology.WorldPlan;
import tsu.geology.mod.api.GroundPulse;

final class GS extends BlockEntity implements IEnergyStorage {
    static final List<Supplier<Block>> parts=new ArrayList<>();
    static Supplier<BlockEntityType<GS>> type;
    static Supplier<WorldPlan> plan;
    static DeepWorld deep;
    static FieldKernel kernel;
    static FieldTuning tuning;
    static Properties profile;
    static void register(IEventBus bus,DeferredRegister.Items items){
        var blocks=DeferredRegister.createBlocks("tsugeology");
        var entities=DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE,"tsugeology");
        for(String id:List.of("gs_frame","gs_shaker","gs_console","gs_mag","gs_em","gs_gr","gs_mast","gs_seis")){
            var block=blocks.<Block>register(id,()->{
                var p=BlockBehaviour.Properties.of().strength(2.5f,3600000).sound(SoundType.METAL).noOcclusion().pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK);
                return id.equals("gs_console")?new Console(p):id.equals("gs_mast")?new Mast(p):new FieldMachine.Piece(p);
            });
            parts.add(block);items.registerSimpleBlockItem(block);
        }
        type=entities.register("gs_console",()->BlockEntityType.Builder.of(GS::new,parts.get(2).get()).build(null));
        blocks.register(bus);entities.register(bus);StationMenu.register(bus);
        bus.addListener((RegisterCapabilitiesEvent e)->e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK,type.get(),(gs,side)->gs));
    }
    static final class Mast extends FieldMachine.Piece {
        Mast(Properties p){super(p);registerDefaultState(defaultBlockState().setValue(BlockStateProperties.LIT,false));}
        protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b){super.createBlockStateDefinition(b);b.add(BlockStateProperties.LIT);}
    }
    private void rotor(ServerLevel l,boolean moving){
        var pos=worldPosition.above(2);var state=l.getBlockState(pos);
        if(state.getBlock() instanceof Mast&&state.getValue(FieldMachine.SLOT)==FieldMachine.socket(BlockPos.ZERO.above(2))&&state.getValue(BlockStateProperties.LIT)!=moving)
            l.setBlock(pos,state.setValue(BlockStateProperties.LIT,moving),2);
    }
    static final class Console extends BaseEntityBlock {
        static final MapCodec<Console> CODEC=simpleCodec(Console::new);
        protected MapCodec<Console> codec(){return CODEC;}
        Console(Properties p){super(p);registerDefaultState(defaultBlockState().setValue(BlockStateProperties.LIT,false).setValue(FieldMachine.KIND,0));}
        protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b){b.add(BlockStateProperties.LIT,FieldMachine.KIND);}
        @Override public boolean onDestroyedByPlayer(BlockState s,Level l,BlockPos p,Player player,boolean harvest,net.minecraft.world.level.material.FluidState fluid){
            return s.getValue(FieldMachine.KIND)==0?super.onDestroyedByPlayer(s,l,p,player,harvest,fluid):FieldMachine.remove(l,p,player);
        }
        @Override public void playerDestroy(Level l,Player player,BlockPos p,BlockState s,BlockEntity be,ItemStack tool){
            if(s.getValue(FieldMachine.KIND)==0)super.playerDestroy(l,player,p,s,be,tool);
        }
        protected RenderShape getRenderShape(BlockState s){return RenderShape.MODEL;}
        public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return new GS(pos,state);}
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level l,BlockState s,BlockEntityType<T> t){
            return l.isClientSide?null:createTickerHelper(t,type.get(),(level,pos,state,gs)->gs.tick((ServerLevel)level));
        }
        @Override protected void onRemove(BlockState state,Level l,BlockPos pos,BlockState next,boolean moving){
            if(!next.is(this)&&l instanceof ServerLevel server&&l.getBlockEntity(pos) instanceof GS gs){
                if(FieldTrace.enabled)FieldTrace.log("server break pos={} charge={}",pos,gs.dockCharge());
                if(!gs.dock.isEmpty())Containers.dropItemStack(l,pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5,gs.dock.removeItemNoUpdate(0));
                gs.rotor(server,false);
                if(gs.formed)transition(server,pos,false);
            }
            super.onRemove(state,l,pos,next,moving);
        }
        protected InteractionResult useWithoutItem(BlockState s,Level level,BlockPos pos,Player p,BlockHitResult hit){
            if(p instanceof ServerPlayer player&&level.dimension()==Level.OVERWORLD&&level.getBlockEntity(pos) instanceof GS gs)StationNet.open(player,gs);
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
    }
    // A one-shot vanilla block event, not persisted or sent to late joiners. BaseEntityBlock
    // forwards it to this BE on both sides; a true server result authorizes the broadcast.
    private static final int IMPACT=73;
    static volatile java.util.function.Consumer<GS> clientImpact=gs->{};
    long impactTick=-1;
    @Override public boolean triggerEvent(int event,int data){
        if(event!=IMPACT)return super.triggerEvent(event,data);
        if(level==null||isRemoved())return false;
        if(level.isClientSide){impactTick=level.getGameTime();clientImpact.accept(this);}
        return true;
    }
    final Scan scan=new Scan();
    RunSheet survey,standby;
    void toggleGrid(){
        var old=survey;old.cancel();
        survey=standby!=null?standby:new RunSheet(tuning,old.method,!old.local);standby=old;
    }
    @Override public void setRemoved(){if(survey!=null)survey.cancel();super.setRemoved();}
    UUID id=UUID.randomUUID();
    int fault=1;
    private boolean formed;
    private int wave=-1;
    Forecast forecast;
    private CompoundTag unsupported;
    boolean readable(){return unsupported==null;}
    GS(BlockPos p,BlockState s){
        super(type.get(),p,s);
        dock.addListener(c->{
            setChanged();
            if(FieldTrace.enabled&&level instanceof ServerLevel)FieldTrace.log("server slot pos={} charge={}",worldPosition,dockCharge());
        });
    }
    public int getEnergyStored(){return scan.energy;}
    public int getMaxEnergyStored(){return Scan.CAP;}
    public int receiveEnergy(int amount,boolean simulate){
        if(!readable())return 0;
        int n=Math.clamp(amount,0,Scan.CAP-scan.energy);
        if(!simulate&&n>0&&!isRemoved()){scan.energy+=n;setChanged();}return isRemoved()?0:n;
    }
    public int extractEnergy(int amount,boolean simulate){return 0;}
    public boolean canReceive(){return !isRemoved();}
    public boolean canExtract(){return false;}
    int inspect(){
        if(!readable()||!(level instanceof ServerLevel server)||level.dimension()!=Level.OVERWORLD||(plan==null&&deep==null))return 1;
        int problem=StationLayout.inspect(server,worldPosition);
        if(problem!=0)return problem;
        int method=getBlockState().getValue(FieldMachine.KIND)-1;
        if(kernel!=null){
            if(survey==null){survey=new RunSheet(tuning,method,false);setChanged();}
            return survey.method==method?0:6;
        }
        if(method==3)return 6;
        if(method!=scan.method){scan.select(method,scan.sector);forecast=null;setChanged();}
        return 0;
    }
    final net.minecraft.world.SimpleContainer dock=new net.minecraft.world.SimpleContainer(1);
    int dockCharge(){return dock.isEmpty()?-1:GpItem.charge(dock.getItem(0));}
    // A small structured witness survives a QA snapshot even when the stand discards logs.
    private CompoundTag lastCopy;
    Archive.Delta copyToDock(){
        var gp=dock.getItem(0);
        if(!readable()||!(gp.getItem() instanceof GpItem)||gp.getCount()!=1||!(level instanceof ServerLevel server))return null;
        var t=StationNet.tag(gp);var store=FieldStore.get(server);
        var result=survey!=null?store.capture(t,survey,worldPosition.asLong(),server.getGameTime()):
            store.update(t,id,worldPosition.asLong(),scan.map,scan.fine,server.getGameTime());
        if(result!=null){gp.set(DataComponents.CUSTOM_DATA,CustomData.of(t));setChanged();}
        if(FieldTrace.enabled){
            lastCopy=new CompoundTag();lastCopy.putLong("tick",server.getGameTime());
            lastCopy.putInt("added",result==null?-1:result.added());lastCopy.putInt("changed",result==null?-1:result.changed());
            lastCopy.putInt("sources",t.getList("gpArchive",10).size());setChanged();
            FieldTrace.log("server copy source={} pos={} result={} {} {}",id,worldPosition,result,FieldTrace.meta(t),FieldTrace.stats(store.selected(t)));
        }
        return result;
    }
    static int transfer(int fe,int reserve,int charge){return Math.max(0,Math.min(256,Math.min(fe-reserve,GpItem.MAX-charge)));}
    void tick(ServerLevel l){
        var now=l.getGameTime();
        if(scan.run||survey!=null&&survey.run||!dock.isEmpty()||now%5==0)fault=inspect();
        if(fault!=1&&formed!=(fault==0)){
            formed=fault==0;wave=formed?0:-1;setChanged();transition(l,worldPosition,formed);
        }
        if(wave>=0&&wave<12&&wave++%3==0){
            int i=(wave-1)/3;var p=worldPosition;
            l.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD,p.getX()+.5,p.getY()-.6+i,p.getZ()+.5,12,i==0?.9:.36,.22,i==0?.9:.36,.045);
        }
        boolean work=fault==0&&(survey!=null?kernel!=null&&survey.work(tuning,scan.energy):scan.working()&&plan!=null);
        if(work||now%5==0||getBlockState().getValue(BlockStateProperties.LIT))rotor(l,work);
        if(getBlockState().getValue(BlockStateProperties.LIT)!=work){
            if(FieldTrace.enabled)FieldTrace.log("server work={} pos={} tick={} method={} sector={} remaining={} fault={} fe={} dock={}",work,worldPosition,now,scan.method,scan.sector,scan.remaining,fault,scan.energy,dockCharge());
            l.setBlock(worldPosition,getBlockState().setValue(BlockStateProperties.LIT,work),2);
        }
        if(!dock.isEmpty()&&fault==0){
            int n=transfer(scan.energy,survey!=null?survey.cost(tuning):scan.run?scan.demand():0,dockCharge());
            if(n>0){GpItem.charge(dock.getItem(0),dockCharge()+n);scan.energy-=n;setChanged();}
        }
        if(!work)return;
        if(survey!=null){
            int cost=survey.cost(tuning);
            if(!survey.step(kernel,worldPosition.getX(),worldPosition.getZ()))return;
            scan.energy-=cost;setChanged();
            if(now>=survey.lastPulse){
                survey.lastPulse=now+tuning.pulseTicks();
                if(survey.method==3)l.blockEvent(worldPosition,getBlockState().getBlock(),IMPACT,0);
                double power=tuning.methods().get(survey.method).impact();
                if(power>0)NeoForge.EVENT_BUS.post(new GroundPulse(l,worldPosition.below(),now,power,
                    GroundPulse.Kind.valueOf(Response.Method.values()[survey.method].name())));
            }
            return;
        }
        if(forecast==null)forecast=new Forecast(plan.get(),worldPosition.getX(),worldPosition.getZ(),profile,scan.method);
        if(!forecast.ready())return;
        boolean pulse=scan.tick(now,scan.detailed()?forecast::detail:forecast::at);setChanged();
        if(pulse){
            l.blockEvent(worldPosition,getBlockState().getBlock(),IMPACT,0);
            NeoForge.EVENT_BUS.post(new GroundPulse(l,worldPosition.below(),now,1.0/3));
        }
    }
    private static void transition(ServerLevel l,BlockPos p,boolean formed){
        l.playSound(null,p,formed?net.minecraft.sounds.SoundEvents.BEACON_ACTIVATE:net.minecraft.sounds.SoundEvents.BEACON_DEACTIVATE,net.minecraft.sounds.SoundSource.BLOCKS,.58f,formed?1.5f:1.2f);
        if(!formed)l.sendParticles(net.minecraft.core.particles.ParticleTypes.SMOKE,p.getX()+.5,p.getY()+.5,p.getZ()+.5,18,.5,.75,.5,.045);
    }
    @Override protected void saveAdditional(CompoundTag t,HolderLookup.Provider r){
        super.saveAdditional(t,r);if(!readable()){t.merge(unsupported);return;}t.putBoolean("formed",formed);t.putUUID("source",id);write(t,scan);
        if(survey!=null)t.put("survey2",survey.save());
        if(standby!=null)t.put("standby2",standby.save());
        if(!dock.isEmpty())t.put("dock",dock.getItem(0).save(r));
        if(FieldTrace.enabled&&lastCopy!=null)t.put("geoFieldCopy",lastCopy.copy());
    }
    @Override protected void loadAdditional(CompoundTag t,HolderLookup.Provider r){
        super.loadAdditional(t,r);unsupported=null;
        if(survey!=null)survey.cancel();survey=standby=null;
        if(t.contains("survey2")&&(survey=RunSheet.load(t.getCompound("survey2")))==null){unsupported=t.copy();return;}
        if(t.contains("standby2")){
            standby=RunSheet.load(t.getCompound("standby2"));
            if(standby==null||survey==null||standby.run||standby.local==survey.local||standby.method!=survey.method){unsupported=t.copy();return;}
        }
        lastCopy=FieldTrace.enabled&&t.contains("geoFieldCopy",10)?t.getCompound("geoFieldCopy").copy():null;
        var item=ItemStack.parseOptional(r,t.getCompound("dock"));
        dock.setItem(0,item);
        if(t.contains("dock")&&(!(item.getItem() instanceof GpItem)||item.getCount()!=1)){
            unsupported=t.copy();scan.run=false;return;
        }
        if(t.contains("sheetVersion")||t.contains("sheet")){
            if(!supported(t)){unsupported=t.copy();scan.run=false;return;}
        }else return;
        formed=t.getBoolean("formed");if(t.hasUUID("source"))id=t.getUUID("source");read(t,scan);forecast=null;
    }
    static void write(CompoundTag t,Scan a){
        t.putInt("sheetVersion",Archive.VERSION);
        if(a.fine!=null){t.putByteArray("detail32",a.fine.clone());t.putInt("focus32",a.focus);}
        t.putByteArray("sheet",a.map.clone());t.putInt("fe",a.energy);t.putInt("method",a.method);t.putInt("sector",a.sector);
        t.putBoolean("run",a.run);t.putBoolean("fast",a.fast);t.putInt("credit",a.credit);t.putLong("pulse",a.nextPulse);
    }
    static boolean supported(CompoundTag t){
        return (!t.contains("sheetVersion")||(t.contains("sheetVersion",net.minecraft.nbt.Tag.TAG_INT)&&t.getInt("sheetVersion")==Archive.VERSION))
            &&Archive.valid(t.getByteArray("sheet"))&&(!t.contains("detail32")&&!t.contains("focus32")||
                Detail.valid(t.getByteArray("detail32"))&&t.contains("focus32",3)&&(t.getInt("focus32")==-1||
                Detail.allowed(t.getInt("focus32"))&&Archive.known(t.getByteArray("sheet"),Math.clamp(t.getInt("method"),0,2),t.getInt("focus32"))));
    }
    static void read(CompoundTag t,Scan a){
        byte[] sheet=t.getByteArray("sheet");
        System.arraycopy(sheet,0,a.map,0,sheet.length);
        a.select(Math.clamp(t.getInt("method"),0,2),Math.clamp(t.getInt("sector"),0,8));
        a.fine=t.contains("detail32")?t.getByteArray("detail32").clone():null;
        if(a.fine!=null&&t.getInt("focus32")>=0)a.focus(t.getInt("focus32"));
        a.energy=Math.clamp(t.getInt("fe"),0,Scan.CAP);a.run=t.getBoolean("run")&&a.remaining>0;a.fast=t.getBoolean("fast");
        a.credit=a.remaining==0?0:Math.clamp(t.getInt("credit"),0,a.duration()-1);a.nextPulse=t.getLong("pulse");
    }
}
