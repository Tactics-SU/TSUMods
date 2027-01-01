package su.tactics.engineering;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.*;

import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.shapes.*;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING;

final class Socket extends BlockEntity {
    static final class Face extends Block implements net.minecraft.world.level.block.EntityBlock {
        final int capacity;
        final boolean port;
        Face(int capacity,boolean port){
            super(Properties.of().strength(2).noOcclusion().pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK));
            this.capacity=capacity;
            this.port=port;
            registerDefaultState(defaultBlockState().setValue(FACING,Direction.UP));
        }
        protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b){b.add(FACING);}
        public BlockState getStateForPlacement(BlockPlaceContext c){
            return defaultBlockState().setValue(FACING,port?Direction.UP:c.getClickedFace());
        }
        protected boolean canSurvive(BlockState s,net.minecraft.world.level.LevelReader world,BlockPos p){
            if(port)return true;
            var face=s.getValue(FACING);
            var support=p.relative(face.getOpposite());
            return world.getBlockState(support).isFaceSturdy(world,support,face);
        }
        protected BlockState updateShape(BlockState s,Direction side,BlockState neighbor,
                net.minecraft.world.level.LevelAccessor world,BlockPos p,BlockPos other){
            if(!port && side==s.getValue(FACING).getOpposite() && !canSurvive(s,world,p))
                return net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
            return super.updateShape(s,side,neighbor,world,p,other);
        }
        protected VoxelShape getShape(BlockState state,BlockGetter l,BlockPos p,CollisionContext ctx){
            return port?Shapes.block():Block.box(3,3,3,13,13,13);
        }
        public BlockEntity newBlockEntity(BlockPos p,BlockState s){return new Socket(p,s);}
        protected InteractionResult useWithoutItem(BlockState s,Level level,BlockPos p,
                net.minecraft.world.entity.player.Player player,BlockHitResult hit){
            // The default block action runs before Item.useOn, even with a nonempty hand.
            if(!player.getMainHandItem().isEmpty() || player.getOffhandItem().getItem() instanceof Reel)
                return InteractionResult.PASS;
            if(level instanceof ServerLevel l)Wires.of(l).diagnose(l,p,capacity,player);
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        protected void onRemove(BlockState s,Level l,BlockPos p,BlockState next,boolean moving){
            if(!s.is(next.getBlock()) && l instanceof ServerLevel server)Wires.of(server).removeAll(server,p);
            super.onRemove(s,l,p,next,moving);
        }
    }
    // A render snapshot, never persisted to the block or its item.
    volatile List<BlockPos> links=List.of();
    // Only canonical, installed edges. No BE/world references and no cached availability.
    private final Map<BlockPos,Span> geometry=new HashMap<>();
    Span spanTo(Socket other){
        var pos=other.getBlockPos();
        var span=geometry.get(pos);
        if(span!=null && span.points().getFirst().equals(tip()) && span.points().getLast().equals(other.tip()))
            return span;
        span=Span.compute(this,other);
        if(span!=null && links.contains(pos))geometry.put(pos,span);
        return span;
    }
    Socket(BlockPos p,BlockState s){super(Parts.SOCKET.get(),p,s);}
    Vec3 tip(){return worldPosition.getCenter().add(0,getBlockState().is(Parts.DATA.get())?.74:0,0);}
    int capacity(){return ((Face)getBlockState().getBlock()).capacity;}
    public void onLoad(){
        super.onLoad();
        if(level instanceof ServerLevel server)refresh(server);
    }
    void refresh(ServerLevel l){
        geometry.clear();
        links=List.copyOf(Wires.of(l).neighbors(worldPosition));
        l.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);
    }
    public ClientboundBlockEntityDataPacket getUpdatePacket(){return ClientboundBlockEntityDataPacket.create(this);}
    public CompoundTag getUpdateTag(HolderLookup.Provider access){
        var tag=new CompoundTag();
        tag.putLongArray("ends",links.stream().mapToLong(BlockPos::asLong).toArray());
        return tag;
    }
    protected void loadAdditional(CompoundTag tag,HolderLookup.Provider access){
        super.loadAdditional(tag,access);
        geometry.clear();
        if(tag.contains("ends"))links=Arrays.stream(tag.getLongArray("ends")).mapToObj(BlockPos::of).toList();
    }
}
