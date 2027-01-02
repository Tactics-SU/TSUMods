package tsu.geology.mod;

import java.util.function.IntPredicate;
import net.minecraft.core.*;
import net.minecraft.server.level.*;
import net.minecraft.world.phys.AABB;
import static tsu.geology.mod.Quarry.*;

/** The original sockets remain theirs until folded. New deployments never write below the anchor. */
final class Outriggers {
    static BlockPos at(Quarry q,int i){return q.getBlockPos().offset(offset(q.front(),i));}
    static boolean belongs(int i,boolean legacy){return legacy?i<END:i<LEGS+4||i>=END;}
    static boolean supported(boolean legacy,IntPredicate ready){
        for(int i=LEGS;i<(legacy?END:RAISED_END);i++)if(belongs(i,legacy)&&!ready.test(i))return false;
        return true;
    }
    static boolean stable(Quarry q){
        var l=q.getLevel();boolean old=q.drive.sockets;
        return supported(old,i->{
            var p=at(q,i);boolean foot=old?i>=LEGS+4:i<LEGS+4;
            return l.hasChunkAt(p)&&l.getBlockState(p)==section(q.front(),i)
                &&(!foot||l.getBlockState(p.below()).isFaceSturdy(l,p.below(),Direction.UP));
        });
    }
    static void fold(Quarry q){
        var l=q.getLevel();q.drive.deployed=false;
        for(int i=LEGS;i<RAISED_END;i++){
            if(!belongs(i,q.drive.sockets))continue;
            var p=at(q,i);
            if(l.hasChunkAt(p)&&l.getBlockState(p)==section(q.front(),i))l.removeBlock(p,false);
        }
        q.drive.sockets=false;
    }
    static boolean deploy(Quarry q,ServerPlayer user){
        var l=(ServerLevel)q.getLevel();
        if(!user.mayBuild())return false;
        // Preflight every jack and the one-block rise of the roof before placing anything.
        for(int i=LEGS;i<RAISED_END;i++){
            if(!belongs(i,false))continue;
            var p=at(q,i);
            if(l.isOutsideBuildHeight(p)||!l.hasChunksAt(p.offset(-1,0,-1),p.offset(1,0,1))
                ||!l.getWorldBorder().isWithinBounds(p)||!l.mayInteract(user,p)||!clearable(l,p,user)||!l.noCollision(new AABB(p)))return false;
            if(i<LEGS+4&&!l.getBlockState(p.below()).isFaceSturdy(l,p.below(),Direction.UP))return false;
        }
        q.drive.sockets=false;
        for(int i=LEGS;i<RAISED_END;i++){
            if(!belongs(i,false))continue;
            var p=at(q,i);
            if(q.isRemoved()||!space(l.getBlockState(p))||!l.setBlock(p,section(q.front(),i),3)){fold(q);return false;}
        }
        q.drive.deployed=true;return true;
    }
}
