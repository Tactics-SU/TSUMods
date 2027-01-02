package tsu.geology.mod;

import java.util.*;
import java.util.function.Supplier;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.minecraft.world.phys.*;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.*;
import net.neoforged.neoforge.registries.DeferredRegister;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;

/** Rear centre is the only inventory, menu, drop and power connector. */
final class Quarry extends BlockEntity {
    static Supplier<Block> base,shell,excavator,rotary;
    static final int BODY=12,LEGS=107,END=115,ROOF=119,RAISED_END=143;
    boolean ek(){return getBlockState().is(excavator.get());}
    boolean rk(){return getBlockState().is(rotary.get());}
    boolean large(){return ek()||rk();}
    boolean accepts(WorkHead head){return head!=null&&(!large()||head==(rk()?WorkHead.ROTOR:WorkHead.BUCKET));}
    static Supplier<BlockEntityType<Quarry>> type;
    static final IntegerProperty PART=IntegerProperty.create("section",1,RAISED_END-1);
    static void register(IEventBus bus,DeferredRegister.Items items){
        WorkHead.register(items);
        var b=DeferredRegister.createBlocks("tsugeology");
        var t=DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE,"tsugeology");
        base=b.register("rkk",()->new Base(props().strength(3,60)));
        shell=b.register("rkk_shell",()->new Shell(props().strength(3,3600000).noLootTable()));
        items.register("rkk",()->new BlockItem(base.get(),new Item.Properties().stacksTo(1)));
        excavator=b.register("ek1",()->new Base(props().strength(3,60)));
        items.register("ek1",()->new BlockItem(excavator.get(),new Item.Properties().stacksTo(1)));
        rotary=b.register("rk1",()->new Base(props().strength(3,60)));
        items.register("rk1",()->new BlockItem(rotary.get(),new Item.Properties().stacksTo(1)));
        type=t.register("rkk",()->BlockEntityType.Builder.of(Quarry::new,base.get(),excavator.get(),rotary.get()).build(null));
        b.register(bus);t.register(bus);QuarryMenu.register(bus);
        bus.addListener((RegisterCapabilitiesEvent e)->{
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK,type.get(),(q,s)->q.port(s)?q.drive:null);
            e.registerBlockEntity(Capabilities.ItemHandler.BLOCK,type.get(),(q,s)->q.port(s)?q.drive.output:null);
        });
    }
    private static BlockBehaviour.Properties props(){return BlockBehaviour.Properties.of().sound(SoundType.METAL).noOcclusion().pushReaction(PushReaction.BLOCK);}
    static BlockPos offset(Direction f,int i){
        if(i>=ROOF)return offset(f,i==ROOF?0:BODY+i-ROOF-1).above(4);
        if(i>=END)return offset(f,LEGS+i-END).above();
        if(i>=BODY){
            int n=i-BODY+1;
            int side=i>=LEGS?((i-LEGS)%2==0?-3:4):(n%6+2)%6-2;
            int row=i>=LEGS?(i-LEGS)%4/2*3:n/6%4;
            return BlockPos.ZERO.relative(f,row).relative(f.getClockWise(),side).above(i>=LEGS?(i-LEGS<4?0:-1):n/24);
        }
        int col=(i+1)%3-1;
        return BlockPos.ZERO.relative(f,i/3%2).relative(f.getClockWise(),col).above(i/6);
    }
    static BlockState section(Direction f,int i){return shell.get().defaultBlockState().setValue(HORIZONTAL_FACING,f).setValue(PART,i);}
    static InteractionResult open(Level l,BlockPos p,Player user){
        if(user instanceof ServerPlayer sp&&l.hasChunkAt(p)&&l.getBlockEntity(p) instanceof Quarry q)
            sp.openMenu(new SimpleMenuProvider((id,inv,u)->new QuarryMenu(id,inv,q),q.getBlockState().getBlock().getName()));
        return InteractionResult.sidedSuccess(l.isClientSide);
    }
    static boolean space(BlockState s){
        return s.isAir()||((s.is(Blocks.SHORT_GRASS)||s.is(Blocks.FERN))&&!s.hasBlockEntity()&&s.getFluidState().isEmpty());
    }
    static boolean clearable(Level l,BlockPos p,Player user){
        var s=l.getBlockState(p);
        return space(s)&&(s.isAir()||l.isClientSide||allowed(l,p,s,user));
    }
    private static boolean allowed(Level l,BlockPos p,BlockState s,Player user){
        return user.mayBuild()&&!user.isSpectator()&&l.getWorldBorder().isWithinBounds(p)&&l.mayInteract(user,p)
            &&!NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(l,p,s,user)).isCanceled()&&l.getBlockState(p)==s;
    }
    // The game already authorized the clicked cell. Check the other cells before removing the controller.
    private boolean dismantling;
    private boolean dismantle(ServerPlayer user,BlockPos hit){
        if(dismantling||isRemoved()||!user.mayBuild()||user.isSpectator()||!level.mayInteract(user,hit))return false;
        dismantling=true;
        try{
            var anchor=getBlockState();var f=front();boolean big=large();
            Map<BlockPos,BlockState> cells=new LinkedHashMap<>();cells.put(worldPosition,anchor);
            for(int i=big?BODY:1;i<(big?RAISED_END:BODY);i++){
                var at=worldPosition.offset(offset(f,i));
                if(!level.hasChunkAt(at)){
                    if(i<LEGS||drive.deployed&&Outriggers.belongs(i,drive.sockets))return false;
                    continue;
                }
                if(level.getBlockState(at)==section(f,i))cells.put(at,section(f,i));
            }
            if(!cells.containsKey(hit))return false;
            for(var e:cells.entrySet())if(!hit.equals(e.getKey())&&!allowed(level,e.getKey(),e.getValue(),user))return false;
            if(isRemoved()||level.getBlockEntity(worldPosition)!=this)return false;
            for(var e:cells.entrySet())if(!level.hasChunkAt(e.getKey())||level.getBlockState(e.getKey())!=e.getValue())return false;
            if(!level.removeBlock(worldPosition,false))return false;
            // Direct hits use the normal Base loot table. Shell has none of its own.
            if(!hit.equals(worldPosition)&&!user.isCreative())
                Block.dropResources(anchor,level,worldPosition,null,user,user.getMainHandItem());
            return true;
        }finally{dismantling=false;}
    }
    static final class Shell extends Block {
        @Override public boolean onDestroyedByPlayer(BlockState s,Level l,BlockPos p,Player player,boolean harvest,FluidState fluid){
            if(l.isClientSide)return false;
            var at=p.subtract(offset(s.getValue(HORIZONTAL_FACING),s.getValue(PART)));
            return player instanceof ServerPlayer sp&&l.hasChunkAt(at)&&l.getBlockEntity(at) instanceof Quarry q&&q.dismantle(sp,p);
        }
        Shell(Properties p){super(p);}
        protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b){b.add(HORIZONTAL_FACING,PART);}
        protected RenderShape getRenderShape(BlockState s){return RenderShape.INVISIBLE;}
        // A section can be unloaded when the anchor is dismantled across a chunk edge.
        protected void onPlace(BlockState s,Level l,BlockPos p,BlockState old,boolean moving){
            if(!l.isClientSide)l.scheduleTick(p,this,100);
        }
        protected void tick(BlockState s,ServerLevel l,BlockPos p,net.minecraft.util.RandomSource rng){
            var f=s.getValue(HORIZONTAL_FACING);var at=p.subtract(offset(f,s.getValue(PART)));
            int i=s.getValue(PART);
            if(l.hasChunkAt(at)){
                var anchor=l.getBlockState(at);
                boolean match=i<BODY?anchor.is(base.get()):anchor.is(excavator.get())||anchor.is(rotary.get());
                if(!match||anchor.getValue(HORIZONTAL_FACING)!=f||i>=LEGS&&l.getBlockEntity(at) instanceof Quarry q&&(!q.drive.deployed||!Outriggers.belongs(i,q.drive.sockets))){
                    l.removeBlock(p,false);return;
                }
            }
            l.scheduleTick(p,this,100);
        }
        protected InteractionResult useWithoutItem(BlockState s,Level l,BlockPos p,Player u,BlockHitResult h){
            return open(l,p.subtract(offset(s.getValue(HORIZONTAL_FACING),s.getValue(PART))),u);
        }
    }
    static final class Base extends BaseEntityBlock {
        static final MapCodec<Base> CODEC=simpleCodec(Base::new);
        Base(Properties p){super(p);}
        @Override public boolean onDestroyedByPlayer(BlockState s,Level l,BlockPos p,Player player,boolean harvest,FluidState fluid){
            return player instanceof ServerPlayer sp&&l.getBlockEntity(p) instanceof Quarry q&&q.dismantle(sp,p);
        }
        protected MapCodec<Base> codec(){return CODEC;}
        protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b){b.add(HORIZONTAL_FACING);}
        protected RenderShape getRenderShape(BlockState s){return RenderShape.MODEL;}
        public BlockEntity newBlockEntity(BlockPos p,BlockState s){return new Quarry(p,s);}
        public BlockState getStateForPlacement(BlockPlaceContext c){
            Level l=c.getLevel();var f=c.getHorizontalDirection();var p=c.getClickedPos();var user=c.getPlayer();
            if(l.dimension()!=Level.OVERWORLD||user==null||!user.mayBuild())return null;
            boolean big=this!=base.get();
            if(big&&p.getY()<=-64)return null;
            for(int i=0;i<(big?LEGS:12);i=i==0&&big?BODY:i+1){
                var at=p.offset(offset(f,i));
                if(!l.hasChunkAt(at)||l.isOutsideBuildHeight(at)||!l.getWorldBorder().isWithinBounds(at)||!l.mayInteract(user,at)
                    ||!clearable(l,at,user)||!l.noCollision(new AABB(at))||i>0&&i<6&&!l.getBlockState(at.below()).isFaceSturdy(l,at.below(),Direction.UP))return null;
            }
            return defaultBlockState().setValue(HORIZONTAL_FACING,f);
        }
        public void setPlacedBy(Level l,BlockPos p,BlockState s,LivingEntity user,ItemStack stack){
            var f=s.getValue(HORIZONTAL_FACING);
            boolean big=this!=base.get();
            for(int i=big?BODY:1;i<(big?LEGS:12);i++){
                var at=p.offset(offset(f,i));
                if(!space(l.getBlockState(at))||!l.setBlock(at,section(f,i),3)){l.removeBlock(p,false);return;}
            }
            if(l.getBlockEntity(p) instanceof Quarry q&&user!=null){q.drive.owner=user.getUUID();q.setChanged();}
        }
        protected InteractionResult useWithoutItem(BlockState s,Level l,BlockPos p,Player u,BlockHitResult h){return open(l,p,u);}
        protected void onRemove(BlockState s,Level l,BlockPos p,BlockState next,boolean moving){
            if(!next.is(this)&&!l.isClientSide){
                if(l.getBlockEntity(p) instanceof Quarry q){
                    Containers.dropContents(l,p,q.drive.buffer);
                    Containers.dropContents(l,p,q.drive.mount);
                }
                var f=s.getValue(HORIZONTAL_FACING);
                boolean big=this!=base.get();
                for(int i=big?BODY:1;i<(big?RAISED_END:12);i++){
                    var at=p.offset(offset(f,i));if(l.hasChunkAt(at)&&l.getBlockState(at)==section(f,i))l.removeBlock(at,false);
                }
            }
            super.onRemove(s,l,p,next,moving);
        }
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level l,BlockState s,BlockEntityType<T> t){
            return l.isClientSide?null:createTickerHelper(t,type.get(),(world,p,state,q)->q.drive.tick((ServerLevel)world));
        }
    }
    final QuarryDrive drive=new QuarryDrive(this);
    Quarry(BlockPos p,BlockState s){super(type.get(),p,s);drive.floor=Math.max(-64,p.getY()-8);drive.height=Math.max(1,p.getY()-drive.floor);}
    Direction front(){return getBlockState().getValue(HORIZONTAL_FACING);}
    boolean port(Direction s){return port(front(),s);}
    static boolean port(Direction facing,Direction side){return side==null||side==facing.getOpposite()||side==Direction.DOWN;}
    BlockPos target(Pit.Cell c,int depth){var f=front();return worldPosition.relative(f,large()?3:1).offset(c.x(f.getStepX(),f.getStepZ()),-1-depth,c.z(f.getStepX(),f.getStepZ()));}
    boolean intact(){
        boolean big=large();
        if(big&&(!drive.deployed||!Outriggers.stable(this)))return false;
        for(int i=big?BODY:0;i<(big?LEGS:12);i++){
            var p=worldPosition.offset(offset(front(),i));
            if(!level.hasChunkAt(p)||i>0&&level.getBlockState(p)!=section(front(),i)||i>0&&i<6&&!level.getBlockState(p.below()).isFaceSturdy(level,p.below(),Direction.UP))return false;
        }
        return true;
    }
    void sync(){setChanged();level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);}
    protected void saveAdditional(CompoundTag t,HolderLookup.Provider r){super.saveAdditional(t,r);drive.save(t,r);}
    protected void loadAdditional(CompoundTag t,HolderLookup.Provider r){super.loadAdditional(t,r);drive.load(t,r);}
    public CompoundTag getUpdateTag(HolderLookup.Provider r){return drive.view();}
    public ClientboundBlockEntityDataPacket getUpdatePacket(){return ClientboundBlockEntityDataPacket.create(this);}
}
