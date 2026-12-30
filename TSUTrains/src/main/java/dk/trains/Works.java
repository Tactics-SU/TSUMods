package dk.trains;

import net.neoforged.neoforge.common.crafting.SizedIngredient;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.shapes.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredRegister;
import java.util.*;
import java.util.function.Supplier;

final class Works extends Block implements EntityBlock {
    static final net.minecraft.world.level.block.state.properties.DirectionProperty FRONT=BlockStateProperties.HORIZONTAL_FACING;
    static final net.minecraft.world.level.block.state.properties.IntegerProperty PART=
            net.minecraft.world.level.block.state.properties.IntegerProperty.create("part",0,2);
    static final int CENTER=1;
    private static final VoxelShape SHAPE=Block.box(0,0,0,16,12,16);
    static final Supplier<Works> BLOCK=Trains.BLOCKS.registerBlock("workbench",Works::new,Properties.of().strength(3,6).noOcclusion().sound(SoundType.METAL).pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK));
    static final Supplier<BlockItem> ITEM=Trains.ITEMS.registerSimpleBlockItem("workbench",BLOCK);
    static final Supplier<MenuType<Menu>> TYPE=BinMenu.MENUS.register("workbench",
        ()->IMenuTypeExtension.create((id,inv,buf)->new Menu(id,inv,ContainerLevelAccess.NULL)));
    static final DeferredRegister<RecipeSerializer<?>> RECIPES=DeferredRegister.create(Registries.RECIPE_SERIALIZER,"tsutrains");
    static void init(IEventBus bus){
        Assembly.TYPES.register(bus);
        RECIPES.register(bus);
    }
    static final Supplier<BlockEntityType<Display>> DISPLAY=Trains.ENTITIES.register("workbench",
            ()->BlockEntityType.Builder.of(Display::new,BLOCK.get()).build(null));

    Works(Properties props){
        super(props);
        registerDefaultState(defaultBlockState().setValue(FRONT,Direction.NORTH).setValue(PART,CENTER));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){builder.add(FRONT,PART);}
    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx){
        var state=defaultBlockState().setValue(FRONT,ctx.getHorizontalDirection().getOpposite());
        var level=ctx.getLevel();
        var player=ctx.getPlayer();
        var collision=player==null?CollisionContext.empty():CollisionContext.of(player);
        for(int offset=-1;offset<=1;offset+=2){
            BlockPos side=at(ctx.getClickedPos(),state,offset);
            if(!level.getWorldBorder().isWithinBounds(side)||!level.hasChunkAt(side)
                    ||!level.getBlockState(side).canBeReplaced(BlockPlaceContext.at(ctx,side,ctx.getClickedFace()))
                    ||!level.isUnobstructed(state,side,collision)
                    ||player!=null&&(!level.mayInteract(player,side)||!player.mayUseItemAt(side,ctx.getClickedFace(),ctx.getItemInHand())))
                return null;
        }
        return state;
    }
    private static BlockPos at(BlockPos pos,BlockState state,int offset){
        return pos.relative(state.getValue(FRONT).getClockWise(),offset);
    }
    static BlockPos center(BlockPos pos,BlockState state){
        return at(pos,state,CENTER-state.getValue(PART));
    }
    @Override public void setPlacedBy(Level level,BlockPos pos,BlockState state,net.minecraft.world.entity.LivingEntity placer,ItemStack stack){
        if(level.isClientSide)return;
        for(int offset=-1;offset<=1;offset+=2)
            level.setBlock(at(pos,state,offset),state.setValue(PART,CENTER+offset),UPDATE_ALL);
    }
    @Override protected void onRemove(BlockState state,Level level,BlockPos pos,BlockState replacement,boolean moving){
        super.onRemove(state,level,pos,replacement,moving);
        if(level.isClientSide||replacement.is(this))return;
        var origin=center(pos,state);
        // Only the directly broken block rolls loot. Removing the rest must not touch adjacent benches.
        for(int part=0;part<3;part++){
            if(part==state.getValue(PART))continue;
            var other=at(origin,state,part-CENTER);
            if(level.getBlockState(other)==state.setValue(PART,part))level.removeBlock(other,false);
        }
    }
    @Override protected BlockState rotate(BlockState state,Rotation rotation){
        return state.setValue(FRONT,rotation.rotate(state.getValue(FRONT)));
    }
    @Override protected BlockState mirror(BlockState state,Mirror mirror){
        return mirror==Mirror.NONE?state:state.rotate(mirror.getRotation(state.getValue(FRONT)))
                .setValue(PART,2-state.getValue(PART));
    }
    @Override protected VoxelShape getShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext ctx){return SHAPE;}
    @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return state.getValue(PART)==CENTER?new Display(pos,state):null;}

    static final class Display extends BlockEntity {
        ItemStack sample=ItemStack.EMPTY;
        Display(BlockPos pos,BlockState state){super(DISPLAY.get(),pos,state);}
        void show(ItemStack output){
            // Only keep the visual configuration. Never retain cargo or a usable inventory slot.
            sample=Livery.of(output).apply(stock(output).item.get().getDefaultInstance());
            setChanged();
            if(level!=null)level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),Block.UPDATE_CLIENTS);
        }
        @Override public CompoundTag getUpdateTag(HolderLookup.Provider lookup){return saveWithoutMetadata(lookup);}
        @Override public ClientboundBlockEntityDataPacket getUpdatePacket(){return ClientboundBlockEntityDataPacket.create(this);}
        @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider lookup){
            super.saveAdditional(tag,lookup);
            if(!sample.isEmpty())tag.put("Display",sample.save(lookup));
        }
        @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider lookup){
            super.loadAdditional(tag,lookup);
            var item=ItemStack.parseOptional(lookup,tag.getCompound("Display"));
            sample=stock(item)==null?ItemStack.EMPTY:item;
        }
    }
    @Override protected InteractionResult useWithoutItem(BlockState state,Level world,BlockPos pos,Player player,BlockHitResult hit){
        var origin=center(pos,state);
        if(!world.isClientSide&&!player.isSpectator()&&world.getBlockEntity(origin) instanceof Display)
            player.openMenu(new SimpleMenuProvider((id,inv,p)->new Menu(id,inv,ContainerLevelAccess.create(world,origin)),getName()));
        return InteractionResult.sidedSuccess(world.isClientSide);
    }

    static Stock stock(ItemStack stack){return stack.getItem() instanceof Trains.Body b?b.stock:null;}
    static final class Menu extends AbstractContainerMenu {
        static final int BUILD=100, RESET=101, PRESET=102;
        static final int[][] PALETTES={{14,4,0,7,14},{11,3,0,8,11},{13,4,12,7,13},{15,14,8,7,15},{0,9,11,8,9}};
        final SimpleContainer input=new SimpleContainer(1);
        final Inventory inventory;
        final ContainerLevelAccess access;
        private final SimpleContainerData config=new SimpleContainerData(6);
        Menu(int id,Inventory inv,ContainerLevelAccess access){
            super(TYPE.get(),id);
            this.inventory=inv;this.access=access;
            addSlot(new Slot(input,0,9,119){
                @Override public boolean mayPlace(ItemStack stack){return stock(stack)!=null;}
            });
            for(int r=0;r<3;r++)for(int i=0;i<9;i++)addSlot(new Slot(inv,9+r*9+i,9+i*18,148+r*18));
            for(int i=0;i<9;i++)addSlot(new Slot(inv,i,9+i*18,206));
            addDataSlots(config);
            select(Stock.FRONT_DIESEL,Livery.FACTORY);
            input.addListener(c->{
                var s=c.getItem(0);
                if(stock(s)!=null)select(stock(s),Livery.of(s));
            });
        }
        @Override public boolean stillValid(Player player){return !player.isSpectator()&&stillValid(access,player,BLOCK.get());}
        @Override public void removed(Player player){
            super.removed(player);
            if(!player.level().isClientSide)clearContainer(player,input);
        }
        @Override public ItemStack quickMoveStack(Player p,int index){
            Slot slot=slots.get(index);
            var stack=slot.getItem();
            if(stack.isEmpty())return ItemStack.EMPTY;
            var copy=stack.copy();
            if(!moveItemStackTo(stack,index==0?1:0,index==0?37:1,index==0))return ItemStack.EMPTY;
            if(stack.isEmpty())slot.setByPlayer(ItemStack.EMPTY);else slot.setChanged();
            return copy;
        }
        Stock selected(){return Stock.values()[config.get(0)];}
        Livery paint(){
            var l=Livery.FACTORY;
            for(int i=0;i<Livery.channels(selected());i++)l=l.with(i,DyeColor.byId(config.get(i+1)));
            return l;
        }
        private void select(Stock stock,Livery paint){
            config.set(0,stock.ordinal());
            for(int i=0;i<5;i++)config.set(i+1,paint.color(i).getId());
        }
        ItemStack result(){
            var in=input.getItem(0);
            return paint().apply(in.isEmpty()?selected().item.get().getDefaultInstance():in.copyWithCount(1));
        }
        Assembly.Bill cost(){
            var in=input.getItem(0);
            var player=inventory.player;
            var parts=new ArrayList<SizedIngredient>();
            var id=ResourceLocation.fromNamespaceAndPath("tsutrains",selected().id);
            var holder=player.level().getRecipeManager().byKey(id);
            if(holder.isEmpty()||!(holder.get().value() instanceof Assembly recipe)
                    ||stock(recipe.result())!=selected()||recipe.areas().size()!=Livery.channels(selected()))
                return new Assembly.Bill(List.of(),new int[36],new int[0],false);
            if(in.isEmpty())parts.addAll(recipe.parts());
            var target=paint();
            var dyes=recipe.dyes(in.isEmpty()?null:Livery.of(in),target);
            boolean valid=in.isEmpty()||stock(in)==selected()&&in.getCount()==1&&!dyes.isEmpty();
            parts.addAll(dyes);
            var bill=Assembly.count(parts,new RecipeInput(){
                public int size(){return 36;}
                public ItemStack getItem(int i){return inventory.getItem(i);}
            });
            return new Assembly.Bill(parts,bill.spent(),bill.have(),
                    valid&&getCarried().isEmpty()&&(player.isCreative()||bill.ready()));
        }
        @Override public boolean clickMenuButton(Player p,int id){
            if(p!=inventory.player||!stillValid(p))return false;
            if(id>=0&&id<Stock.values().length&&input.isEmpty())config.set(0,id);
            else if(id>=16&&id<16+16*Livery.channels(selected()))config.set(1+(id-16)/16,id%16);
            else if(id==RESET)select(selected(),Livery.FACTORY);
            else if(id>=PRESET && id<PRESET+PALETTES.length){
                for(int i=0;i<5;i++)config.set(1+i,PALETTES[id-PRESET][i]);
            }
            else if(id==BUILD&&!p.level().isClientSide){
                var bill=cost();
                if(!bill.ready())return false;
                var output=result();
                if(!p.isCreative())for(int i=0;i<36;i++)if(bill.spent()[i]>0)inventory.removeItem(i,bill.spent()[i]);
                input.clearContent();
                setCarried(output);
                access.execute((level,pos)->{
                    if(level.getBlockEntity(pos) instanceof Display display)display.show(output);
                });
                inventory.setChanged();
            }else return false;
            broadcastChanges();
            return true;
        }
    }
}
