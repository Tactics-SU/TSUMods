package su.tactics.engineering;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import su.tactics.engineering.api.*;
import su.tactics.engineering.api.PowerSnapshot.State;
import su.tactics.multiblocks.api.*;

record Center(State state, BlockPos data, EnergyInput input) {
    private Center(State state){ this(state,null,null); }

    static Center inspect(BlockEntity be){
        if(!(be instanceof NetworkController controller) || be.isRemoved())return new Center(State.INVALID);
        if(!(be.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread())
            return new Center(State.UNAVAILABLE);
        var layout=controller.centerLayout();
        var plan=CenterPattern.lookup(be,layout);
        if(plan==null || Features.of(plan).rules().isEmpty())return new Center(State.INVALID);
        var anchor=be.getBlockPos();
        var result=Inspection.inspect(level,plan,anchor,layout.front(),Inspection.Availability.TICKING,false);
        if(result.status()==Inspection.Status.UNLOADED)return new Center(State.UNAVAILABLE);
        if(result.status()!=Inspection.Status.VALID || result.positions("section").isEmpty()
            || level.getBlockEntity(anchor)!=be)return new Center(State.INVALID);
        var port=result.positions("data").getFirst();
        var fe=result.positions("fe").getFirst();
        if(!(level.getBlockEntity(fe) instanceof EnergyInput input) || input.isRemoved()
            || Span.socket(level,port)==null)return new Center(State.INVALID);
        // The FE normal fixes the occupied side. Two displaced shells sharing that
        // face would put a wall in the other's air gap. A coincident shell has
        // exactly one terminal (the remaining windows are glass or the FE input).
        return new Center(State.READY,port,input);
    }
}
