package tsu.geology.mod;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.particles.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.items.wrapper.InvWrapper;
import tsu.geology.mod.api.GroundPulse;

final class QuarryDrive implements IEnergyStorage {
    static final int CAP=128000;
    final Quarry q;
    final SimpleContainer buffer=new SimpleContainer(18),mount=new SimpleContainer(1);
    WorkHead head(){return WorkHead.of(mount.getItem(0));}
    WorkHead visible;
    int skipped;
    boolean deployed,sockets;
    long jackChanged=-100;
    final Settling settling=new Settling();
    final QuarryTrace trace=new QuarryTrace();
    private final RotorFeed feed=new RotorFeed();
    int residual;
    void event(String name){if(QuarryTrace.enabled)trace.event(this,name);}
    private boolean loading;
    final InvWrapper output=new InvWrapper(buffer){
        public ItemStack insertItem(int slot,ItemStack stack,boolean simulate){return stack;}
        public boolean isItemValid(int slot,ItemStack stack){return false;}
    };
    UUID owner;
    int radius=16,lower=8,height=8,floor,layer,index,mined,energy,status,obstacle=-1;
    private boolean cleared;
    boolean started(){return cleared||layer!=0||index!=0;}
    void startClearance(){
        if(!q.large()||started())return;
        cleared=true;layer=Pit.firstDepth(q.getBlockPos().getY());
        feed.reset();sweep.clear();event("clearance");
    }
    Pit.Shape profile(){return new Pit.Shape(radius,lower,height);}
    boolean preview,running,creative;
    int oldX,oldZ=1,x,z=1;long received;
    private long pulse=-40;
    QuarryDrive(Quarry machine){
        q=machine;buffer.addListener(c->q.setChanged());
        mount.addListener(c->{if(!loading&&q.hasLevel()&&!q.isRemoved()){
            visible=head();resetMotion();feed.reset();
            if(settling.active()&&visible!=null&&settling.fan!=(visible==WorkHead.BUCKET)){
                settling.fan=visible==WorkHead.BUCKET;settling.index=0;
            }
            if(!running&&status!=2&&sweep.valid())status=visible==null?13:0;q.sync();
        }});
    }
    int y(){return q.getBlockPos().getY()-1-layer;}
    public int getEnergyStored(){return energy;}
    public int getMaxEnergyStored(){return CAP;}
    public int extractEnergy(int amount,boolean simulate){return 0;}
    public boolean canExtract(){return false;}
    public boolean canReceive(){return true;}
    public int receiveEnergy(int amount,boolean simulate){
        int accepted=Math.clamp(amount,0,CAP-energy);
        if(!simulate&&accepted>0){energy+=accepted;q.setChanged();}return accepted;
    }
    // The vanilla pick is a loot context only; the mounted item owns wear.
    private ItemStack cutter;
    private ItemStack cutter(ServerLevel l){
        if(cutter==null||!cutter.is(head().pick())){
            cutter=new ItemStack(head().pick());
            cutter.enchant(l.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SILK_TOUCH),1);
        }
        return cutter;
    }
    private boolean fits(List<ItemStack> drops){
        if(drops.isEmpty())return true;
        if(drops.size()==1&&drops.getFirst().getCount()==1)return buffer.canAddItem(drops.getFirst());
        var trial=new SimpleContainer(buffer.getContainerSize());
        for(int i=0;i<buffer.getContainerSize();i++)trial.setItem(i,buffer.getItem(i).copy());
        for(var item:drops)if(!trial.addItem(item.copy()).isEmpty())return false;
        return true;
    }
    final Sweep sweep=new Sweep();
    int nextId(){return sweep.next(profile().radius(layer),layer,head()==WorkHead.BUCKET);}
    Pit.Cell nextCell(){int r=profile().radius(layer);return Pit.cell(r,0,nextId());}
    private int advance(int id){
        if(id<0)return 1;
        sweep.mark(id);
        if(++index==profile().size(layer)){layer++;index=0;sweep.clear();}
        return y()<floor?2:1;
    }
    int step(ServerLevel l,ServerPlayer user){
        if(y()<floor)return 2;
        if(!sweep.valid())return 15;
        if(!q.accepts(head()))return 13;
        int id=nextId();sweep.lock(id);return cut(l,user,id,nextCell(),layer);
    }
    private int cut(ServerLevel l,ServerPlayer user,int id,Pit.Cell c,int depth){
        var p=q.target(c,depth);obstacle=-1;
        // Destruction also touches neighbours (fluids, gravity and lighting).
        if(!l.hasChunksAt(p.offset(-1,0,-1),p.offset(1,0,1)))return 3;
        x=c.right();z=c.forward();
        if(!l.getWorldBorder().isWithinBounds(p)||!l.mayInteract(user,p))return skip(id);
        var s=l.getBlockState(p);
        if(s.isAir()){if(QuarryTrace.enabled)trace.air();}else{
            obstacle=BuiltInRegistries.BLOCK.getId(s.getBlock());
            // Do not drain water/lava. Leave protected machines, inventories and bedrock intact.
            if(s.hasBlockEntity()||s.is(Quarry.shell.get())||s.getDestroySpeed(l,p)<0
                    ||!s.getFluidState().isEmpty()&&s.getFluidState().createLegacyBlock().is(s.getBlock()))return skip(id);
            var part=mount.getItem(0);var h=head();
            var tool=cutter(l);
            if(s.requiresCorrectToolForDrops()&&!tool.isCorrectToolForDrops(s))return 12;
            if(!h.funded(energy,creative))return 5;
            var drops=Block.getDrops(s,l,p,null,null,tool);
            if(!fits(drops))return 6;
            var event=new BlockEvent.BreakEvent(l,p,s,user);
            boolean denied=NeoForge.EVENT_BUS.post(event).isCanceled();
            if(q.isRemoved()||mount.getItem(0)!=part)return 4;
            if(denied||l.getBlockState(p)!=s)return skip(id);
            if(!fits(drops))return 6;
            if(!l.removeBlock(p,false))return skip(id);
            for(var stack:drops){
                var rest=buffer.addItem(stack);if(!rest.isEmpty())Block.popResource(l,q.getBlockPos().above(2),rest);
            }
            mined++;obstacle=-1;
            if(!creative){
                energy=h.afterCut(energy,false);
                int damage=h.wear(part.getDamageValue(),false);
                if(damage>=part.getMaxDamage()){
                    mount.removeItemNoUpdate(0);visible=null;
                }else part.setDamageValue(damage);
            }
            long now=l.getGameTime();
            if(now%4==0)l.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK,s),p.getX()+.5,p.getY()+.8,p.getZ()+.5,4,.28,.2,.28,.05);
            if(now-pulse>=40){
                pulse=now;l.playSound(null,p,SoundEvents.PISTON_CONTRACT,SoundSource.BLOCKS,.8f,.55f);
                NeoForge.EVENT_BUS.post(new GroundPulse(l,p,now,.55,GroundPulse.Kind.QUARRY));
            }
        }
        int result=advance(id);
        return result==1&&head()==null?14:result;
    }
    private int skip(int id){if(id>=0)skipped++;obstacle=-1;return advance(id);}
    private boolean workingArc(ServerLevel level,int depth,int ring,int round){
        return feed.working(depth,ring,round,c->{
            var p=q.target(c,depth);
            if(!level.hasChunkAt(p))return true; // do not fast-forward an unknown chunk
            var state=level.getBlockState(p);
            return round==0?!state.isAir():state.getBlock() instanceof FallingBlock;
        });
    }
    private int cleanup(ServerLevel l,ServerPlayer user){
        var s=settling;var shape=profile();boolean bucket=head()==WorkHead.BUCKET;
        if(s.waiting())return 1;
        if(bucket&&phase==EXTEND)return move(LOWER,3);
        if(bucket&&phase==LOWER)phase=PULL;
        int depth=s.depth,r=shape.radius(depth);
        if(!bucket&&!s.checking()){
            int ring=s.cell(shape).ring();
            if(!workingArc(l,depth,ring,s.round+1)){
                do{s.advance(shape,layer,false);}while(s.active()&&s.depth==depth&&s.delay==0&&s.cell(shape).ring()==ring);
                return !s.active()&&y()<floor?2:1;
            }
            if(QuarryTrace.enabled)trace.track(this,depth,ring);
        }
        int cuts=0,metre=-1;
        for(int i=0;i<Settling.BUDGET;i++){
            var c=s.cell(shape);var p=q.target(c,depth);
            if(!l.hasChunkAt(p))return 3;
            var line=Sweep.lane(r,s.id(shape));
            boolean sand=l.getBlockState(p).getBlock() instanceof FallingBlock;
            if(s.checking()){
                if(sand)s.residual++;
                s.advance(shape,layer,false);
            }else if(!sand){
                s.advance(shape,layer,false);
                if(!bucket){
                    armDepth=depth;x=c.right();z=c.forward();span=feed.duration(false,0);wait=span-1;
                    if(QuarryTrace.enabled)trace.air();break;
                }
            }else{
                if(bucket&&phase==HOME){armDepth=depth;x=c.right();z=c.forward();return move(EXTEND,6);}
                if(cuts>0&&metre!=(int)line.reach())return 1;
                if(QuarryTrace.enabled)trace.track(this,depth,bucket?line.number():c.ring());
                int before=mined;armDepth=depth;
                int ticks=head().ticks(l.getBlockState(p).getDestroySpeed(l,p));
                int result=cut(l,user,-1,c,depth);
                if(result!=1&&result!=14)return result;
                if(before==mined)s.residual++;
                s.advance(shape,layer,before!=mined);
                if(result==14)return result;
                if(!bucket){span=feed.duration(before!=mined,ticks);wait=span-1;break;}
                if(before!=mined){
                    if(bucket)load=Math.min(8,load+1);
                    span=cuts==0?ticks:Math.max(span,ticks);wait=span-1;cuts++;metre=(int)line.reach();
                }
            }
            boolean end=!s.active()||s.depth!=depth||s.delay>0;
            if(bucket&&phase==PULL&&s.endsStroke(shape,depth,line.number()))return move(LIFT,Math.max(4,span));
            if(end||cuts>=(bucket?3:1))break;
        }
        return !s.active()&&y()<floor?2:1;
    }
    private int cycle(ServerLevel l,ServerPlayer user){
        if(!q.accepts(head()))return 13;
        int old=layer;boolean cleaning=settling.active();
        int result=cleaning&&!unloading()?cleanup(l,user):drive(l,user);
        if(cleaning&&!settling.active()){
            residual=settling.residual;event("settled");
        }
        if(old<0&&layer!=old){
            feed.reset();event(layer==0?"clearance-complete":"clearance-layer");
        }else if(layer!=old){
            settling.begin(layer,y()<floor);settling.fan=head()==WorkHead.BUCKET;
            residual=0;feed.reset();event("settle");
        }
        if(result==2)return settling.active()?1:residual>0?19:2;
        return result;
    }
    // A stroke moves visual material only. Loot is committed at the cut, never on tipping.
    static final int HOME=0,EXTEND=1,LOWER=2,PULL=3,LIFT=4,RETURN=5,TIP=6;
    int phase,load,armDepth,span=1,oldPhase,oldDepth,oldLoad;
    private int wait;
    boolean unloading(){return phase>=LIFT;}
    void resetMotion(){phase=HOME;wait=load=0;span=1;armDepth=layer;}
    private int move(int stage,int ticks){phase=stage;span=ticks;wait=ticks-1;return 1;}
    private int drive(ServerLevel l,ServerPlayer user){
        boolean bucket=head()==WorkHead.BUCKET;
        if(!bucket&&y()>=floor){
            var c=nextCell();int ring=c.ring();
            if(QuarryTrace.enabled)trace.track(this,layer,ring);
            if(!workingArc(l,layer,ring,0)){
                int old=layer;
                do{advance(nextId());if(QuarryTrace.enabled)trace.air();}while(layer==old&&nextCell().ring()==ring);
                return 1;
            }
        }
        if(bucket&&y()>=floor&&(phase==HOME||phase==PULL)){
            var shape=profile();int r=shape.radius(layer);int lane=Sweep.lane(r,nextId()).number();
            for(int n=0;n<Settling.BUDGET;n++){
                var p=q.target(nextCell(),layer);
                if(!l.hasChunkAt(p))return 3;
                if(!l.getBlockState(p).isAir())break;
                if(QuarryTrace.enabled)trace.air();
                int old=layer;advance(nextId());
                if(layer!=old||bucket&&phase==PULL&&Sweep.lane(r,nextId()).number()!=lane)
                    return bucket&&phase==PULL?move(LIFT,4):1;
                if(n==Settling.BUDGET-1)return 1;
            }
        }
        if(bucket)switch(phase){
            case HOME->{
                if(y()<floor)return 2;
                var c=nextCell();x=c.right();z=c.forward();armDepth=layer;return move(EXTEND,6);
            }
            case EXTEND->{return move(LOWER,3);}
            case LOWER->phase=PULL;
            case LIFT->{return move(RETURN,6);}
            case RETURN->{load=0;return move(TIP,4);}
            case TIP->{resetMotion();return settling.active()?1:y()<floor?2:drive(l,user);}
        }
        if(y()<floor)return 2;
        int r=profile().radius(layer);armDepth=layer;span=1;
        var line=Sweep.lane(r,nextId());
        if(bucket&&QuarryTrace.enabled)trace.track(this,layer,line.number());
        for(int i=0;i<(bucket?3:1);i++){
            int before=mined;
            var p=q.target(nextCell(),layer);
            int ticks=1;
            if(head()!=null&&l.hasChunksAt(p.offset(-1,0,-1),p.offset(1,0,1))&&l.getWorldBorder().isWithinBounds(p)){
                var state=l.getBlockState(p);
                if(!state.isAir())ticks=head().ticks(state.getDestroySpeed(l,p));
            }
            int result=step(l,user);
            if(mined!=before){
                span=Math.max(span,ticks);if(bucket)load=Math.min(8,load+1);
            }
            if(result>2)return result;
            if(!bucket){
                span=feed.duration(mined!=before,span);wait=span-1;return result;
            }
            wait=span-1;
            if(layer!=armDepth||line.number()!=Sweep.lane(r,nextId()).number())return move(LIFT,Math.max(span,4));
            if((int)line.reach()!=(int)Sweep.lane(r,nextId()).reach())break;
        }
        return 1;
    }
    void tick(ServerLevel l){
        if(!running||status>=3&&l.getGameTime()%20!=0)return;
        if(wait>0){wait--;return;}
        ServerPlayer user=owner==null?null:l.getServer().getPlayerList().getPlayer(owner);
        int prev=status;
        if(l.dimension()!=Level.OVERWORLD||user==null||user.level()!=l||user.isSpectator()||!user.mayBuild()||creative&&!user.isCreative())status=7;
        else if(q.large()&&(!deployed||!Outriggers.stable(q)))status=deployed?18:16;
        else if(!q.intact())status=8;
        else status=cycle(l,user);
        if(status==2||status==4||status>=7)running=false;
        if(QuarryTrace.enabled&&status!=prev){if(!running)trace.finish(this);event("state");}
        if(status!=prev||status==1)q.sync();
    }
    CompoundTag view(){
        var t=new CompoundTag();t.putInt("radius",radius);t.putInt("layer",layer);t.putInt("index",index);t.putInt("status",status);
        t.putInt("bottomRadius",lower);t.putInt("designLayers",height);t.putInt("endY",floor);
        t.putBoolean("clearanceStarted",cleared);t.putBoolean("deployed",deployed);t.putBoolean("sockets",sockets);
        t.putInt("phase",phase);t.putInt("armDepth",armDepth);t.putInt("fill",load);t.putInt("span",span);
        t.putInt("headType",head()==null?0:head().ordinal()+1);
        t.putBoolean("run",running);t.putBoolean("preview",preview);t.putInt("xArm",x);t.putInt("zArm",z);return t;
    }
    void save(CompoundTag t,HolderLookup.Provider r){
        t.merge(view());t.putInt("obstacle",obstacle);t.putInt("floor",floor);t.putInt("mined",mined);t.putInt("energy",energy);t.putBoolean("fast",creative);
        t.putInt("residual",residual);t.putInt("rotorTicks",feed.ticks);
        settling.save(t);t.putInt("wait",wait);sweep.save(t);t.putInt("skipped",skipped);
        if(!mount.isEmpty())t.put("headItem",mount.getItem(0).save(r));
        if(owner!=null)t.putUUID("owner",owner);
        for(int i=0;i<18;i++)if(!buffer.getItem(i).isEmpty())t.put("slot"+i,buffer.getItem(i).save(r));
    }
    void load(CompoundTag t,HolderLookup.Provider r){
        radius=Math.clamp(t.getInt("radius"),Pit.MIN,Pit.MAX);
        cleared=Pit.clearanceLocked(t);
        layer=Math.clamp(t.getInt("layer"),cleared?Pit.firstDepth(q.getBlockPos().getY()):0,384);
        floor=Math.clamp(t.getInt(t.contains("endY")?"endY":"floor"),-64,319);
        var shape=Pit.restore(t,radius,q.getBlockPos().getY()-floor);
        height=shape.height();lower=shape.lower();
        index=Math.clamp(t.getInt("index"),0,shape.size(layer)-1);status=Math.clamp(t.getInt("status"),0,19);
        running=t.getBoolean("run");preview=t.getBoolean("preview");oldX=x;oldZ=z;x=t.getInt("xArm");z=t.getInt("zArm");
        if(q.hasLevel())received=q.getLevel().getGameTime();
        if(q.hasLevel()&&deployed!=t.getBoolean("deployed"))jackChanged=received;
        deployed=t.getBoolean("deployed");sockets=deployed&&(!t.contains("sockets")||t.getBoolean("sockets"));
        oldPhase=phase;oldDepth=armDepth;oldLoad=load;
        phase=t.getInt("phase");armDepth=t.contains("armDepth")?t.getInt("armDepth"):layer;
        load=t.getInt("fill");span=Math.clamp(t.getInt("span"),1,12);wait=Math.clamp(t.getInt("wait"),0,11);
        visible=switch(t.getInt("headType")){case 1->WorkHead.ROTOR;case 2->WorkHead.BUCKET;default->null;};
        if(!t.contains("floor"))return;
        loading=true;
        // Pre-slot machines get their former wheel exactly once, never refill an empty new socket.
        try{mount.setItem(0,t.contains("headType")?ItemStack.parseOptional(r,t.getCompound("headItem")):new ItemStack(WorkHead.ROTOR.item.get()));}
        finally{loading=false;}
        visible=head();skipped=t.getInt("skipped");
        if(status==9||status==10||status==11)status=0;
        residual=t.getInt("residual");feed.reset();feed.ticks=Math.clamp(t.getInt("rotorTicks"),2,12);
        settling.load(t,shape,layer);
        if(settling.active()&&t.getIntArray("settling").length==6){settling.fan=head()==WorkHead.BUCKET;resetMotion();}
        sweep.load(t,shape.radius(layer),layer,index);
        if(!sweep.valid()){running=false;status=15;}
        obstacle=t.contains("obstacle")?t.getInt("obstacle"):-1;mined=t.getInt("mined");energy=Math.clamp(t.getInt("energy"),0,CAP);creative=t.getBoolean("fast");
        owner=t.hasUUID("owner")?t.getUUID("owner"):null;
        for(int i=0;i<18;i++)buffer.setItem(i,ItemStack.parseOptional(r,t.getCompound("slot"+i)));
    }
}
