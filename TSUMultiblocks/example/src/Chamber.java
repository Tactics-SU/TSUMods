package org.example.multiblock;

import java.util.List;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.*;
import net.neoforged.neoforge.registries.DeferredRegister;
import su.tactics.multiblocks.api.*;
import su.tactics.multiblocks.api.Blueprint.*;
import su.tactics.multiblocks.api.Cuboids.*;

/** Test-only controller. No inventory, BE, network protocol or persistent size. */
final class Chamber extends Block {
    static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks("mbexample");
    static final DeferredRegister.Items ITEMS=DeferredRegister.createItems("mbexample");
    static final java.util.function.Supplier<Chamber> BLOCK=BLOCKS.register("chamber",Chamber::new);
    static { ITEMS.registerSimpleBlockItem("chamber",BLOCK); }
    private static Family family;
    private Chamber(){
        super(Properties.of().strength(2).lightLevel(s->s.getValue(LIT)?12:0));
        registerDefaultState(defaultBlockState().setValue(HORIZONTAL_FACING,Direction.NORTH).setValue(LIT,false));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){
        builder.add(HORIZONTAL_FACING,LIT);
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context){
        return defaultBlockState().setValue(HORIZONTAL_FACING,context.getHorizontalDirection().getOpposite());
    }
    @Override protected void onPlace(BlockState state,Level level,BlockPos pos,BlockState old,boolean moving){
        if(!level.isClientSide && !old.is(this))level.scheduleTick(pos,this,1);
    }
    @Override protected void tick(BlockState state,ServerLevel level,BlockPos pos,RandomSource random){
        var match=family.inspect(level,pos,state.getValue(HORIZONTAL_FACING),Inspection.Availability.TICKING,null,false);
        var status=match.result().status();
        if(status!=Inspection.Status.UNLOADED && state.getValue(LIT)!=(status==Inspection.Status.VALID))
            level.setBlockAndUpdate(pos,state.cycle(LIT));
        level.scheduleTick(pos,this,10);
    }
    static void install(){
        var block=BLOCK.get();
        var controller=new Option("controller",f->block.defaultBlockState().setValue(HORIZONTAL_FACING,f),
            (s,f)->s.is(block)&&s.getValue(HORIZONTAL_FACING)==f);
        var iron=Option.block("frame",Blocks.IRON_BLOCK);
        var glass=Option.block("window",Blocks.GLASS);
        var port=Option.block("port",Blocks.WAXED_COPPER_BLOCK);
        var range=new Axis(4,16,1);
        family=new Family(ResourceLocation.parse("mbexample:chamber"),range,range,range,s->true,
            s->s.is(Blocks.GLASS)||s.is(Blocks.IRON_BLOCK)||s.is(Blocks.WAXED_COPPER_BLOCK)||s.is(block),
            s->s.is(Blocks.IRON_BLOCK),(shape,p,region)->{
                String key=p.toShortString();
                return switch(region){
                    case CONTROLLER -> Cell.part("controller",p,controller);
                    case EDGE,CORNER -> Cell.part(key,p,iron);
                    case INSIDE -> Cell.air(key,p);
                    default -> p.equals(new BlockPos(1,1,shape.depth()-1))
                        ?Cell.part(key,p,port,glass):Cell.part(key,p,glass,port);
                };
            },s->List.of(new Limit("port",1,1)));
        Cuboids.register(family,new Multiblocks.Entry(family.initial(),block,s->s.getValue(HORIZONTAL_FACING),block,
            stack->false,level->true),new Features.Profile("block.mbexample.chamber",List.of(),List.of(),null,null));
    }
}
