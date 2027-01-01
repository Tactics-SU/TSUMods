package su.tactics.engineering;

import java.util.*;
import java.util.function.*;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import su.tactics.engineering.api.*;
import su.tactics.multiblocks.api.Blueprint;
import su.tactics.multiblocks.api.Blueprint.*;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.*;

final class CenterPattern {
    private record Key(Block terminal, Block section, FixedLayout.Origin origin) {}
    private static final Map<Key,Blueprint> plans=new HashMap<>();

    static Blueprint create(ResourceLocation id,Block terminal,CenterLayout layout){
        var key=new Key(Objects.requireNonNull(terminal),layout.sectionBlock(),layout.origin());
        var plan=plans.computeIfAbsent(key,k->template(id,k::terminal,k::section,k.origin()));
        if(!plan.id().equals(id))throw new IllegalArgumentException("Conflicting center ID: "+id);
        return plan;
    }

    static Blueprint lookup(BlockEntity terminal,CenterLayout layout){
        return plans.get(new Key(terminal.getBlockState().getBlock(),layout.sectionBlock(),layout.origin()));
    }

    private static Option plain(String role,Supplier<Block> block){
        return new Option(role,f->block.get().defaultBlockState(),(s,f)->s.is(block.get()));
    }

    static Direction normal(BlockPos p,Direction front){
        if(p.getY()==0)return Direction.DOWN;
        if(p.getZ()==0)return front;
        if(p.getZ()==5)return front.getOpposite();
        return p.getX()==0?front.getClockWise():front.getCounterClockWise();
    }

    private static Cell slot(String key,BlockPos p,Option panel,Option special,boolean preset){
        return preset?Cell.part(key,p,special,panel):Cell.part(key,p,panel,special);
    }

    static Blueprint template(ResourceLocation id,Supplier<Block> terminal,Supplier<Block> section,FixedLayout.Origin origin){
        var pivot=new BlockPos(origin.x()+1,origin.y(),0);
        var controller=new Option("controller",f->terminal.get().defaultBlockState().setValue(HORIZONTAL_FACING,f),
            (s,f)->s.is(terminal.get()) && s.getValue(HORIZONTAL_FACING)==f);
        var casing=plain("casing",()->Parts.CASE.get());
        var glass=plain("glass",()->Blocks.GLASS);
        var data=plain("data",()->Parts.DATA.get());
        var core=plain("section",section);
        var empty=Option.air("empty");
        var cells=new ArrayList<Cell>();
        for(int x=0;x<6;x++)for(int y=0;y<4;y++)for(int z=0;z<6;z++){
            var p=new BlockPos(x,y,z);
            String key="cell_"+x+"_"+y+"_"+z;
            boolean middle=x>=2 && x<=3 && z>=2 && z<=3;
            int faces=(x==0||x==5?1:0)+(y==0||y==3?1:0)+(z==0||z==5?1:0);
            if(p.equals(pivot))cells.add(Cell.part("controller",p,controller));
            else if(faces>=2)cells.add(Cell.part(key,p,casing));
            else if(faces==0)cells.add(middle?slot(key,p,empty,core,y==1 && z==3):Cell.air(key,p));
            else if(y==3)cells.add(middle?slot(key,p,casing,data,x==2 && z==3):Cell.part(key,p,casing));
            else {
                var fe=new Option("fe",f->Parts.ENERGY.get().defaultBlockState().setValue(FACING,normal(p,f)),
                    (s,f)->s.is(Parts.ENERGY.get()) && s.getValue(FACING)==normal(p,f));
                cells.add(slot(key,p,y==0?casing:glass,fe,y==0 && x==1 && z==4));
            }
        }
        return new Blueprint(id,pivot,cells,List.of(new Limit("data",1,1),new Limit("fe",1,1)));
    }
}
