package tsu.geology.mod;

import java.util.*;
import java.util.function.Supplier;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

/** A kit owns a fixed set of cells. Zero values are reserved for loose pre-upgrade blocks. */
final class FieldMachine extends Item {
    static final IntegerProperty KIND=IntegerProperty.create("machine",0,5);
    static final IntegerProperty SLOT=IntegerProperty.create("socket",0,45);
    static final List<Supplier<Item>> items=new ArrayList<>();
    static final List<String> names=List.of("ms1","ems1","grs1","ss1","rb1");
    static void register(DeferredRegister.Items registry){
        for(int i=0;i<names.size();i++){int kind=i+1;items.add(registry.register(names.get(i),()->new FieldMachine(kind)));}
    }
    final int kind;
    FieldMachine(int kind){super(new Item.Properties().stacksTo(1));this.kind=kind;}
    static int socket(BlockPos offset){return 1+offset.getX()+1+3*(offset.getZ()+1)+9*(offset.getY()+1);}
    static BlockPos offset(int socket){int n=socket-1;return new BlockPos(n%3-1,n/9-1,n/3%3-1);}
    static Map<BlockPos,BlockState> cells(BlockPos root,BlockState controller){
        int kind=controller.getValue(KIND);
        var result=new LinkedHashMap<BlockPos,BlockState>();result.put(root,controller);
        if(kind==5)RigLayout.parts(root,controller,result);else StationLayout.parts(root,controller,result);
        result.replaceAll((p,s)->p.equals(root)?s:s.setValue(SLOT,socket(p.subtract(root))));return result;
    }
    static boolean ground(Level l,BlockPos root,int kind){
        var p=root.below(kind==5?1:2);return !l.isOutsideBuildHeight(p)&&l.getBlockState(p).isFaceSturdy(l,p,Direction.UP);
    }
    public InteractionResult useOn(UseOnContext ctx){
        var user=ctx.getPlayer();var level=ctx.getLevel();var c=new BlockPlaceContext(ctx);
        if(user==null||!user.mayBuild()||level.dimension()!=Level.OVERWORLD||!c.canPlace())return InteractionResult.FAIL;
        var base=c.getClickedPos();var root=kind==5?base:base.above();
        var state=kind==5?Rig.part(0).defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,c.getHorizontalDirection().getOpposite()):GS.parts.get(2).get().defaultBlockState();
        var all=cells(root,state.setValue(KIND,kind));var old=new LinkedHashMap<BlockPos,BlockState>();
        for(var p:all.keySet()){
            if(!level.hasChunkAt(p)||level.isOutsideBuildHeight(p)||!level.getWorldBorder().isWithinBounds(p)||!level.mayInteract(user,p)
                ||!Quarry.clearable(level,p,user)||!level.noCollision(new AABB(p)))return InteractionResult.FAIL;
            old.put(p,level.getBlockState(p));
        }
        if(!ground(level,root,kind))return InteractionResult.FAIL;
        if(level.isClientSide)return InteractionResult.SUCCESS;
        var placed=new ArrayList<BlockPos>();
        for(var e:all.entrySet()){
            var p=e.getKey();if(level.getBlockState(p)!=old.get(p)||!level.setBlock(p,e.getValue(),2)){
                for(var q:placed.reversed())if(level.getBlockState(q)==all.get(q))level.setBlock(q,old.get(q),2);
                return InteractionResult.FAIL;
            }
            placed.add(p);
        }
        if(!user.isCreative())ctx.getItemInHand().shrink(1);
        return InteractionResult.CONSUME;
    }
    // Removing a console switches its mast off. LIT is animation, not ownership.
    static boolean matches(BlockState actual,BlockState expected){
        if(actual==expected)return true;
        return expected!=null&&actual.getBlock() instanceof GS.Mast&&actual.is(expected.getBlock())
            &&actual.setValue(BlockStateProperties.LIT,expected.getValue(BlockStateProperties.LIT))==expected;
    }
    private static final Set<BlockPos> breaking=new HashSet<>();
    static boolean remove(Level level,BlockPos hit,Player player){
        if(!(player instanceof ServerPlayer sp)||!sp.mayBuild()||sp.isSpectator())return false;
        int index=level.getBlockState(hit).getOptionalValue(SLOT).orElse(0);
        BlockPos root=index==0?hit:hit.subtract(offset(index));
        if(!level.hasChunkAt(root)||!breaking.add(root))return false;
        try{
            var state=level.getBlockState(root);int kind=state.getOptionalValue(KIND).orElse(0);if(kind==0)return false;
            var all=cells(root,state);if(!all.containsKey(hit))return false;
            var owned=new LinkedHashMap<BlockPos,BlockState>();
            for(var e:all.entrySet()){
                var p=e.getKey();if(!level.hasChunkAt(p)||!level.mayInteract(sp,p)||!level.getWorldBorder().isWithinBounds(p))return false;
                var actual=level.getBlockState(p);if(!matches(actual,e.getValue())){if(p.equals(hit))return false;continue;}
                owned.put(p,actual);
                if(!p.equals(hit)&&NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level,p,actual,sp)).isCanceled())return false;
            }
            for(var e:owned.entrySet())if(!level.hasChunkAt(e.getKey())||level.getBlockState(e.getKey())!=e.getValue())return false;
            if(!level.removeBlock(root,false))return false;
            for(var e:owned.entrySet())if(!e.getKey().equals(root)&&matches(level.getBlockState(e.getKey()),e.getValue()))level.removeBlock(e.getKey(),false);
            if(!sp.isCreative())Block.popResource(level,hit,new ItemStack(items.get(kind-1).get()));
            return true;
        }finally{breaking.remove(root);}
    }
    static class Piece extends Block {
        Piece(Properties p){super(p);registerDefaultState(defaultBlockState().setValue(SLOT,0));}
        protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b){b.add(SLOT);}
        public boolean onDestroyedByPlayer(BlockState s,Level l,BlockPos p,Player player,boolean harvest,FluidState fluid){
            return s.getValue(SLOT)==0?super.onDestroyedByPlayer(s,l,p,player,harvest,fluid):remove(l,p,player);
        }
        @Override public void playerDestroy(Level l,Player player,BlockPos p,BlockState s,net.minecraft.world.level.block.entity.BlockEntity be,ItemStack tool){
            if(s.getValue(SLOT)==0)super.playerDestroy(l,player,p,s,be,tool);
        }
        protected InteractionResult useWithoutItem(BlockState s,Level l,BlockPos p,Player player,BlockHitResult hit){
            int i=s.getValue(SLOT);if(i==0)return InteractionResult.PASS;
            var root=p.subtract(offset(i));if(!l.hasChunkAt(root))return InteractionResult.PASS;
            var state=l.getBlockState(root);if(state.getOptionalValue(KIND).orElse(0)==0||!matches(s,cells(root,state).get(p)))return InteractionResult.PASS;
            return state.useWithoutItem(l,player,new BlockHitResult(hit.getLocation(),hit.getDirection(),root,false));
        }
    }
}
