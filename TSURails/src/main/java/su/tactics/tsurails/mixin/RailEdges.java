package su.tactics.tsurails.mixin;

import com.minecolonies.core.entity.pathfinding.MNode;
import com.minecolonies.core.entity.pathfinding.PathingOptions;
import com.minecolonies.core.entity.pathfinding.world.CachingBlockLookup;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.BaseRailBlock;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.tactics.tsurails.OneWay;

/** Optional: applies only to MineColonies' worker-side snapshot, never reads a ServerLevel on a path thread. */
@Pseudo @Mixin(targets="com.minecolonies.core.entity.pathfinding.pathjobs.AbstractPathJob",remap=false)
abstract class RailEdges {
    @Shadow protected CachingBlockLookup cachedBlockLookup;
    @Shadow private PathingOptions pathingOptions;
    @Inject(method="exploreInDirection(Lcom/minecolonies/core/entity/pathfinding/MNode;III)V",at=@At("HEAD"),cancellable=true)
    private void tsurails$check(MNode from,int dx,int dy,int dz,CallbackInfo ci){
        if(!pathingOptions.canUseRails() || Math.abs(dx)+Math.abs(dz)!=1)return;
        var a=cachedBlockLookup.getBlockState(from.x,from.y,from.z);
        var b=cachedBlockLookup.getBlockState(from.x+dx,from.y+dy,from.z+dz);
        if(!(a.getBlock() instanceof BaseRailBlock) || !(b.getBlock() instanceof BaseRailBlock))return;
        Direction d=dx>0?Direction.EAST:dx<0?Direction.WEST:dz>0?Direction.SOUTH:Direction.NORTH;
        if(!OneWay.allows(a,d)||!OneWay.allows(b,d))ci.cancel();
    }
}
