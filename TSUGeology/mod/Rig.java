package tsu.geology.mod;

import java.util.*;
import java.util.function.Supplier;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.*;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.registries.DeferredRegister;

final class Rig extends BlockEntity implements IEnergyStorage {
    static final List<Supplier<Block>> parts=new ArrayList<>();
    static Supplier<BlockEntityType<Rig>> type;
    static Supplier<Item> rod,empty,box,bit;
    static Map<String,Block[]> ores;
    static Block part(int i){return parts.get(i).get();}
    static void register(IEventBus bus,DeferredRegister.Items items,Map<String,Block[]> registry){
        ores=registry;
        var blocks=DeferredRegister.createBlocks("tsugeology");
        var entities=DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE,"tsugeology");
        for(String id:RigLayout.IDS){
            var block=blocks.<Block>register(id,()->{
                var p=BlockBehaviour.Properties.of().strength(2.5f,3600000).sound(SoundType.METAL).noOcclusion().pushReaction(PushReaction.BLOCK);
                return switch(id){
                    case "rb_well" -> new Well(p);
                    case "rb_console" -> new Panel(p,1);
                    case "rb_receiver" -> new Panel(p,-1);
                    case "rb_mast" -> new Mast(p);
                    default -> new FieldMachine.Piece(p); // rotationally symmetric feet and drive
                };
            });
            parts.add(block);items.registerSimpleBlockItem(block);
        }
        rod=items.register("rb_rod",()->new Item(new Item.Properties()));
        bit=items.register("rb_bit",()->new Item(new Item.Properties().durability(1024)));
        empty=items.register("rb_case",()->new Item(new Item.Properties()));
        box=items.register("rb_core",CoreBox::new);
        type=entities.register("rb_well",()->BlockEntityType.Builder.of(Rig::new,part(0)).build(null));
        blocks.register(bus);entities.register(bus);RigMenu.register(bus);
        bus.addListener((RegisterCapabilitiesEvent e)->e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK,type.get(),(rig,side)->rig));
    }
    static InteractionResult open(Level l,BlockPos pos,Player p){
        if(p instanceof ServerPlayer sp&&l.dimension()==Level.OVERWORLD&&l.hasChunkAt(pos)&&l.getBlockEntity(pos) instanceof Rig rig&&rig.unknown==null)
            sp.openMenu(new SimpleMenuProvider((id,inv,user)->new RigMenu(id,inv,rig),Component.translatable("geo.rb.title")));
        return InteractionResult.sidedSuccess(l.isClientSide);
    }
    /** Facing is always the rig front, including on the rear-facing receiver. */
    private abstract static class Oriented extends FieldMachine.Piece {
        Oriented(Properties p){super(p);registerDefaultState(defaultBlockState().setValue(HORIZONTAL_FACING,Direction.SOUTH));}
        protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b){super.createBlockStateDefinition(b);b.add(HORIZONTAL_FACING);}
        protected BlockState rotate(BlockState s,Rotation r){return s.setValue(HORIZONTAL_FACING,r.rotate(RigLayout.front(s)));}
        protected BlockState mirror(BlockState s,Mirror m){return s.rotate(m.getRotation(RigLayout.front(s)));}
    }
    static final class Panel extends Oriented {
        final int offset;
        Panel(Properties p,int offset){super(p);this.offset=offset;}
        public BlockState getStateForPlacement(BlockPlaceContext c){
            var pos=c.getClickedPos();var level=c.getLevel();
            var preferred=offset==1?c.getHorizontalDirection().getOpposite():c.getHorizontalDirection();
            var chosen=preferred;
            for(var f:Direction.Plane.HORIZONTAL){
                var at=RigLayout.anchor(pos,f,offset);
                if(!level.hasChunkAt(at))continue;
                var state=level.getBlockState(at);
                if(state.getBlock() instanceof Well&&RigLayout.front(state)==f){chosen=f;if(f==preferred)break;}
            }
            return defaultBlockState().setValue(HORIZONTAL_FACING,chosen);
        }
        protected BlockState updateShape(BlockState s,Direction side,BlockState neighbor,LevelAccessor l,BlockPos p,BlockPos at){
            if(neighbor.getBlock() instanceof Well&&RigLayout.anchor(p,RigLayout.front(neighbor),offset).equals(at))
                return s.setValue(HORIZONTAL_FACING,RigLayout.front(neighbor));
            return s;
        }
        protected InteractionResult useWithoutItem(BlockState s,Level l,BlockPos pos,Player p,BlockHitResult hit){
            var at=RigLayout.anchor(pos,RigLayout.front(s),offset);
            if(!l.hasChunkAt(at))return InteractionResult.PASS;
            var well=l.getBlockState(at);
            return well.getBlock() instanceof Well&&RigLayout.front(well)==RigLayout.front(s)?open(l,at,p):InteractionResult.PASS;
        }
    }
    static final class Mast extends Oriented {
        Mast(Properties p){super(p);}
        private BlockState align(BlockState s,BlockState below){
            return below.getBlock() instanceof Well||below.getBlock() instanceof Mast?s.setValue(HORIZONTAL_FACING,RigLayout.front(below)):s;
        }
        public BlockState getStateForPlacement(BlockPlaceContext c){
            return align(defaultBlockState().setValue(HORIZONTAL_FACING,c.getHorizontalDirection().getOpposite()),c.getLevel().getBlockState(c.getClickedPos().below()));
        }
        protected BlockState updateShape(BlockState s,Direction side,BlockState neighbor,LevelAccessor l,BlockPos p,BlockPos at){
            return side==Direction.DOWN?align(s,neighbor):s;
        }
    }
    static final class Well extends BaseEntityBlock {
        static final MapCodec<Well> CODEC=simpleCodec(Well::new);
        protected MapCodec<Well> codec(){return CODEC;}
        Well(Properties p){super(p);registerDefaultState(defaultBlockState().setValue(BlockStateProperties.LIT,false).setValue(HORIZONTAL_FACING,Direction.SOUTH));}
        protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b){b.add(BlockStateProperties.LIT,HORIZONTAL_FACING,FieldMachine.KIND);}
        @Override public boolean onDestroyedByPlayer(BlockState s,Level l,BlockPos p,Player player,boolean harvest,net.minecraft.world.level.material.FluidState fluid){
            return s.getValue(FieldMachine.KIND)==0?super.onDestroyedByPlayer(s,l,p,player,harvest,fluid):FieldMachine.remove(l,p,player);
        }
        @Override public void playerDestroy(Level l,Player player,BlockPos p,BlockState s,net.minecraft.world.level.block.entity.BlockEntity be,ItemStack tool){
            if(s.getValue(FieldMachine.KIND)==0)super.playerDestroy(l,player,p,s,be,tool);
        }
        public BlockState getStateForPlacement(BlockPlaceContext c){return defaultBlockState().setValue(HORIZONTAL_FACING,c.getHorizontalDirection().getOpposite());}
        protected BlockState rotate(BlockState s,Rotation r){return s.setValue(HORIZONTAL_FACING,r.rotate(RigLayout.front(s)));}
        protected BlockState mirror(BlockState s,Mirror m){return s.rotate(m.getRotation(RigLayout.front(s)));}
        protected RenderShape getRenderShape(BlockState s){return RenderShape.MODEL;}
        public BlockEntity newBlockEntity(BlockPos pos,BlockState s){return new Rig(pos,s);}
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level l,BlockState s,BlockEntityType<T> t){
            return l.isClientSide?null:createTickerHelper(t,type.get(),(level,pos,state,rig)->rig.tick((ServerLevel)level));
        }
        protected InteractionResult useWithoutItem(BlockState s,Level l,BlockPos pos,Player p,BlockHitResult hit){return open(l,pos,p);}
        protected void onRemove(BlockState s,Level l,BlockPos pos,BlockState next,boolean moving){
            if(!next.is(this)&&!l.isClientSide&&l.getBlockEntity(pos) instanceof Rig rig){
                if(!rig.reserved.isEmpty())Containers.dropItemStack(l,pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5,rig.reserved);
                for(int i=0;i<4;i++)if(!rig.slots.getItem(i).isEmpty())Containers.dropItemStack(l,pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5,rig.slots.removeItemNoUpdate(i));
            }
            super.onRemove(s,l,pos,next,moving);
        }
    }
    final SimpleContainer slots=new SimpleContainer(4);
    ItemStack reserved=ItemStack.EMPTY;
    boolean hasBit(){return slots.getItem(3).is(bit.get());}
    boolean reserve(){
        if(!reserved.isEmpty())return true;
        if(!slots.getItem(1).is(empty.get()))return false;
        reserved=slots.removeItem(1,1);setChanged();return !reserved.isEmpty();
    }
    Bore hole=new Bore();
    int fault=1;
    private CompoundTag unknown;
    Rig(BlockPos pos,BlockState state){super(type.get(),pos,state);slots.addListener(c->setChanged());}
    boolean readable(){return unknown==null;}
    int collar(){return worldPosition.getY()-1;}
    int limit(){return Bore.limit(rods(),collar(),level.getMinBuildHeight());}
    int status(){
        if(fault!=0)return fault;
        if(!reserved.isEmpty()&&!hasBit())return 14;
        if(!hole.run&&!hole.bottom)return hole.size()>0&&limit()==hole.size()-1?9:0;
        return hole.status();
    }
    int rods(){return slots.getItem(0).is(rod.get())?slots.getItem(0).getCount():0;}
    public int getEnergyStored(){return hole.energy;}
    public int getMaxEnergyStored(){return Bore.CAP;}
    public boolean canReceive(){return !isRemoved()&&readable();}
    public boolean canExtract(){return false;}
    public int extractEnergy(int amount,boolean simulate){return 0;}
    public int receiveEnergy(int amount,boolean simulate){
        if(!canReceive())return 0;
        int n=Math.clamp(amount,0,Bore.CAP-hole.energy);
        if(!simulate&&n>0){hole.energy+=n;setChanged();}return n;
    }
    private String material(ServerLevel l,int depth){
        var pos=worldPosition.below(1+depth);
        if(pos.getY()<l.getMinBuildHeight())return Bore.STOP;
        if(!l.hasChunkAt(pos))return null;
        var s=l.getBlockState(pos);
        if(s.isAir())return Bore.AIR;
        if(s.hasBlockEntity())return null;
        if(s.is(Blocks.BEDROCK))return Bore.STOP;
        if(!s.getFluidState().isEmpty())return Bore.FLUID;
        if(s.getDestroySpeed(l,pos)<0)return Bore.STOP;
        for(var entry:ores.entrySet())for(var block:entry.getValue())if(s.is(block))return "+"+entry.getKey();
        if(s.is(BlockTags.DEEPSLATE_ORE_REPLACEABLES))return Bore.HARD;
        if(s.is(BlockTags.STONE_ORE_REPLACEABLES))return Bore.ROCK;
        if(s.is(BlockTags.DIRT)||s.is(BlockTags.SAND)||s.is(Blocks.GRAVEL))return Bore.SOIL;
        return Bore.LOST;
    }
    void tick(ServerLevel l){
        if(!readable())return;
        long now=l.getGameTime();if(!hole.run&&now%10!=0&&!getBlockState().getValue(BlockStateProperties.LIT))return;
        fault=RigLayout.inspect(l,worldPosition);
        if(fault>1&&hole.run){hole.run=false;setChanged();}
        if(hole.run&&(!hasBit()||reserved.isEmpty()||limit()!=hole.target)){hole.run=false;setChanged();}
        int before=hole.size();boolean running=hole.run;
        int paid=fault==0?hole.step(rods(),d->material(l,d)):0;
        if(!hole.fast&&hole.size()>before){
            var tool=slots.getItem(3);int damage=tool.getDamageValue()+Bore.wear(hole.samples.get(before));
            if(damage>=tool.getMaxDamage())slots.removeItem(3,1);else tool.setDamageValue(damage);
        }
        switch(hole.afterStep(running)){
            case PACK -> pack();
            case RETURN_EMPTY -> returnCase(l);
            case HOLD -> {}
        }
        boolean work=paid>0;
        if(work||hole.changed){setChanged();hole.changed=false;}
        if(getBlockState().getValue(BlockStateProperties.LIT)!=work)l.setBlock(worldPosition,getBlockState().setValue(BlockStateProperties.LIT,work),2);
        if(work&&now%12==0){
            l.playSound(null,worldPosition,SoundEvents.PISTON_CONTRACT,SoundSource.BLOCKS,.38f,1.35f);
            l.sendParticles(ParticleTypes.POOF,worldPosition.getX()+.5,worldPosition.getY()+.96,worldPosition.getZ()+.5,3,.28,.05,.28,.01);
        }
    }
    void returnCase(ServerLevel l){
        if(reserved.isEmpty())return;
        var rest=reserved;reserved=ItemStack.EMPTY;
        var input=slots.getItem(1);
        if(input.isEmpty())slots.setItem(1,rest);
        else if(ItemStack.isSameItemSameComponents(input,rest)&&input.getCount()<input.getMaxStackSize())input.grow(1);
        else Containers.dropItemStack(l,worldPosition.getX()+.5,worldPosition.getY()+1,worldPosition.getZ()+.5,rest);
        setChanged();
    }
    boolean pack(){
        if(!(level instanceof ServerLevel server)||!slots.getItem(2).isEmpty()||!hole.canPack()||!reserve())return false;
        var stack=CoreBox.make(hole,worldPosition.below(),server.getGameTime());
        hole.packed();reserved=ItemStack.EMPTY;slots.setItem(2,stack);setChanged();return true;
    }
    protected void saveAdditional(CompoundTag t,HolderLookup.Provider r){
        super.saveAdditional(t,r);if(unknown!=null){t.merge(unknown);return;}
        if(!reserved.isEmpty())t.put("reservedCase",reserved.save(r));
        t.put("bore",hole.save());for(int i=0;i<4;i++)if(!slots.getItem(i).isEmpty())t.put("slot"+i,slots.getItem(i).save(r));
    }
    protected void loadAdditional(CompoundTag t,HolderLookup.Provider r){
        super.loadAdditional(t,r);unknown=null;slots.clearContent();
        if(!t.contains("bore")&&t.isEmpty())return;
        var b=Bore.load(t.getCompound("bore"));if(b==null){unknown=t.copy();return;}hole=b;
        reserved=ItemStack.parseOptional(r,t.getCompound("reservedCase"));
        if(t.contains("reservedCase")&&(!reserved.is(empty.get())||reserved.getCount()!=1)){unknown=t.copy();return;}
        for(int i=0;i<4;i++)slots.setItem(i,ItemStack.parseOptional(r,t.getCompound("slot"+i)));
    }
}
