package su.tactics.research;

import java.util.UUID;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import su.tactics.engineering.api.*;
import su.tactics.engineering.api.FixedLayout.Origin;
import su.tactics.multiblocks.api.*;
import su.tactics.research.Selection.Signal;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
import static su.tactics.multiblocks.api.Inspection.Status.*;

/** A data endpoint, never a production machine or a container. */
final class Center extends BlockEntity implements NetworkController,TreeMenu.Source {
    public boolean manual() { return false; }
    public Component getDisplayName() { return Component.translatable("block.tsuresearch.terminal"); }
    public boolean stillValid(net.minecraft.world.entity.player.Player p) {
        return p instanceof net.minecraft.server.level.ServerPlayer player && Links.authorized(player,this,Ownership.player(player));
    }
    public void reopen(net.minecraft.server.level.ServerPlayer player) { CenterMenu.open(player,this,0); }
    static final int COST=8, PER_SECTION=2;
    static final int DARK=0, IDLE=1, ACTIVE=2, WARNING=3;
    final AssemblyFeedback feedback=new AssemblyFeedback();
    private Controller.Watch watch;
    private boolean loading=true;
    UUID serial=UUID.randomUUID();
    UUID placer;
    int capacity(ServerLevel level) {
        var shape=structure(level);
        return shape.status()==VALID ? shape.positions("section").size()*PER_SECTION : 0;
    }
    final Service service=new Service();
    int visual;

    Center(BlockPos p,BlockState s) { super(Laboratory.CENTER.get(),p,s); }
    @Override public CenterLayout centerLayout() {
        var state=getBlockState();
        return new CenterLayout(state.getValue(HORIZONTAL_FACING),Laboratory.SECTION.get(),state.getValue(Terminal.ORIGIN));
    }
    @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider access) {
        super.saveAdditional(tag,access);
        tag.putUUID("installation",serial);
        if(placer!=null) tag.putUUID("placer",placer);
    }
    @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider access) {
        if(tag.contains("coreVisual")) {
            visual=tag.getByte("coreVisual");
            return;
        }
        super.loadAdditional(tag,access);
        if(tag.hasUUID("installation")) serial=tag.getUUID("installation");
        placer=tag.hasUUID("placer") ? tag.getUUID("placer") : null;
    }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider access) {
        var tag=new CompoundTag();
        tag.putByte("coreVisual",(byte)visual);
        return tag;
    }

    private Inspection.Result inspect(ServerLevel level,Origin origin,boolean details) {
        return Inspection.inspect(level,Terminal.plans.get(origin),worldPosition,getBlockState().getValue(HORIZONTAL_FACING),
            Inspection.Availability.TICKING,details);
    }
    Inspection.Result structure(ServerLevel level) {
        return inspect(level,getBlockState().getValue(Terminal.ORIGIN),false);
    }
    private Signal signal(ServerLevel level,Origin origin,boolean hints) {
        if(origin==Origin.LEGACY) return Signal.NONE;
        var result=inspect(level,origin,hints);
        if(result.status()==VALID) return Signal.COMPLETE;
        if(result.status()==UNLOADED) return Signal.UNKNOWN;
        if(!hints) return Signal.NONE;
        for(var detail:result.details()) {
            var p=detail.cell().at();
            int edges=(p.getX()==0 || p.getX()==5 ? 1:0)+(p.getZ()==0 || p.getZ()==5 ? 1:0)
                      +(p.getY()==0 || p.getY()==3 ? 1:0);
            if(edges>=2 && detail.match()==null)
                return result.positions("section").isEmpty() ? Signal.NONE : Signal.CLUE;
        }
        return Signal.FRAME;
    }
    private void choose(ServerLevel level,boolean hints) {
        var state=getBlockState();
        var current=state.getValue(Terminal.ORIGIN);
        var next=Selection.resolve(current,o->signal(level,o,hints));
        if(next!=null && current!=next) level.setBlockAndUpdate(worldPosition,state.setValue(Terminal.ORIGIN,next));
    }
    void placed(ServerLevel level,UUID by) {
        placer=by;
        setChanged();
        feedback.placed(level);
        loading=false;
        choose(level,true);
        watch=new Controller.Watch(level,worldPosition,getBlockState(),Terminal.plans.values());
    }
    void tick(ServerLevel level) {
        boolean wasFormed=!loading && watch==null;
        if(loading) {
            loading=false;
            choose(level,false);
        } else if(watch!=null && (watch.rotated(getBlockState()) || watch.sample(level))) {
            choose(level,true);
        }
        var status=structure(level).status();
        if(wasFormed && status!=VALID) {
            // A whole shell may have shifted between ticks. Do not baseline the new shell
            // as an unchanged incomplete one while waiting for another player interaction.
            var before=getBlockState();
            choose(level,true);
            if(before!=getBlockState()) status=structure(level).status();
        }
        var state=getBlockState();
        int next=DARK;
        if(status==VALID) {
            watch=null;
            service.update(level,this,capacity(level));
            next=switch(service.state) {
                case ACTIVE -> ACTIVE;
                case FULL,NO_POWER,NO_TEAM -> WARNING;
                default -> IDLE;
            };
        } else {
            if(watch==null || watch.rotated(state)) watch=new Controller.Watch(level,worldPosition,state,Terminal.plans.values());
            if(watch.unavailable()) status=UNLOADED;
        }
        feedback.observe(level,Terminal.plan(state),worldPosition,state.getValue(HORIZONTAL_FACING),status);
        if(visual!=next) {
            visual=next;
            level.sendBlockUpdated(worldPosition,state,state,Block.UPDATE_CLIENTS);
        }
    }
    static Component message(String key,Object... values) {
        return Component.translatable("center.tsuresearch."+key,values);
    }
    Component diagnostic(ServerLevel level) {
        var result=structure(level);
        if(result.status()==UNLOADED) return message("unavailable");
        if(result.status()!=VALID) {
            for(var issue:result.issues()) {
                if(issue.error()==Inspection.Error.RULE) return message("empty");
                if(issue.pos()!=null) return message(issue.error()==Inspection.Error.OBSTRUCTED ? "obstruction" : "wrong",issue.pos().toShortString());
                if("fe".equals(issue.role()) || "data".equals(issue.role())) return message(issue.role());
            }
            return message("invalid");
        }
        var power=Engineering.power(this);
        if(power.state()!=PowerSnapshot.State.READY) return message(power.state().name().toLowerCase(java.util.Locale.ROOT));
        int n=result.positions("section").size();
        return message(service.state==Service.State.NO_POWER ? "low" : "ready",n,n*PER_SECTION,power.storedFE(),power.capacityFE());
    }
}
