package su.tactics.research;

import com.mojang.serialization.MapCodec;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.IEventBus;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.StateDefinition;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
import net.minecraft.world.level.storage.loot.LootParams;
import su.tactics.engineering.api.*;
import su.tactics.multiblocks.api.AssemblyFeedback;
import su.tactics.multiblocks.api.Inspection.Status;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

class Laboratory extends BaseEntityBlock {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("tsuresearch");
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("tsuresearch");
    private static final DeferredRegister<BlockEntityType<?>> TYPES =
        DeferredRegister.create(net.minecraft.core.registries.Registries.BLOCK_ENTITY_TYPE,"tsuresearch");
    private static final java.util.function.Supplier<Laboratory> BLOCK =
        BLOCKS.register("laboratory", () -> new Controller(Properties.of().strength(3)));
    private static final java.util.function.Supplier<Laboratory> TABLE =
        BLOCKS.register("desk", () -> new Laboratory(Properties.of().strength(2)));
    static final java.util.function.Supplier<BlockEntityType<Lab>> TYPE =
        TYPES.register("laboratory", () -> BlockEntityType.Builder.of(Laboratory::entity,BLOCK.get(),TABLE.get()).build(null));

    private static final java.util.function.Supplier<Block> MODULE=module("mechanical_module"),
        METAL=module("metallurgical_module"), ELECTRIC=module("electrical_module");

    static final java.util.function.Supplier<Block> SECTION=module("core_section");
    static final java.util.function.Supplier<Terminal> TERMINAL =
        BLOCKS.register("terminal",()->new Terminal(Properties.of().strength(3)));
    static final java.util.function.Supplier<BlockEntityType<Center>> CENTER =
        TYPES.register("terminal",()->BlockEntityType.Builder.of(Center::new,TERMINAL.get()).build(null));

    private static java.util.function.Supplier<Block> module(String id) {
        var block=BLOCKS.<Block>register(id,()->new TransparentBlock(Properties.of().strength(3).noOcclusion()) {});
        ITEMS.register(id,()->new BlockItem(block.get(),new Item.Properties()));
        return block;
    }
    static List<Block> modules() { return List.of(MODULE.get(),METAL.get(),ELECTRIC.get()); }
    static ResourceLocation field(ModuleSnapshot snapshot) {
        if(snapshot==null || snapshot.state()!=ModuleSnapshot.State.READY) return null;
        var block=snapshot.type();
        return block==MODULE.get()?Rules.MECHANICS : block==METAL.get()?Rules.METALLURGY :
               block==ELECTRIC.get()?Rules.ELECTRICS : null;
    }
    static void register(IEventBus bus) {
        ITEMS.register("laboratory", () -> new Portable.Item(BLOCK.get()));
        ITEMS.register("desk", () -> new Portable.Item(TABLE.get()));
        ITEMS.register("terminal",()->new BlockItem(TERMINAL.get(),new Item.Properties()));
        var panel=BLOCKS.register("panel",Panel::new);
        ITEMS.register("panel",()->new BlockItem(panel.get(),new Item.Properties()));
        ITEMS.register("remote",Remote::new);
        for(String id : List.of("mechanical_pack",
                "physics_pack",
                "metallurgy_pack",
                "geology_pack",
                "chemistry_pack",
                "electrics_pack",
                "electronics_pack",
                "biology_pack",
                "ecology_pack",
                "military_pack",
                "nuclear_pack",
                "magic_pack",
                "space_pack"))
            ITEMS.register(id,()->new Item(new Item.Properties()));
        bus.addListener(Remote::register);
        DeskMenu.register(bus);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        TYPES.register(bus);
        bus.addListener((FMLCommonSetupEvent event) -> event.enqueueWork(() -> {
            Controller.registerPlans(BLOCK.get());
            Terminal.registerPlans(TERMINAL.get());
        }));
        if (net.neoforged.fml.ModList.get().isLoaded("tsuwrench")) WrenchBridge.install(bus);
    }

    static FixedLayout mechanicalLayout(BlockState state) {
        return new FixedLayout(state.getValue(HORIZONTAL_FACING),8,4,MODULE.get(),4,2,state.getValue(Controller.ORIGIN));
    }

    Laboratory(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(HORIZONTAL_FACING,Direction.NORTH));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b) {
        b.add(HORIZONTAL_FACING);
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext c) {
        return defaultBlockState().setValue(HORIZONTAL_FACING,c.getHorizontalDirection().getOpposite());
    }
    private static Lab entity(BlockPos p, BlockState s) {
        return s.is(TABLE.get()) ? new Lab(p,s) : new Mechanical(p,s);
    }
    @Override protected MapCodec<Laboratory> codec() { return simpleCodec(Laboratory::new); }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state) { return entity(pos,state); }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level,BlockState state,BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, TYPE.get(), (world,pos,s,lab) -> lab.tick((ServerLevel)world));
    }
    @Override public void setPlacedBy(Level level,BlockPos pos,BlockState state,LivingEntity entity,ItemStack stack) {
        if (level instanceof ServerLevel server && level.getBlockEntity(pos) instanceof Lab lab) {
            if (lab instanceof Mechanical machine) machine.feedback.placed(server);
            lab.restoreLocal(Portable.local(stack),level.registryAccess());
            lab.placer = entity instanceof Player p ? p.getUUID() : null;
            lab.setChanged();
        }
    }
    @Override protected void onRemove(BlockState state,Level level,BlockPos pos,BlockState next,boolean moving) {
        if (!next.is(this) && level instanceof ServerLevel server && level.getBlockEntity(pos) instanceof Mechanical machine) {
            Progress.get(server).links.removed(machine);
            machine.feedback.removed(server,Controller.plan(state),pos,state.getValue(HORIZONTAL_FACING));
        }
        super.onRemove(state,level,pos,next,moving);
    }
    @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,BlockHitResult hit) {
        if (player instanceof net.minecraft.server.level.ServerPlayer server && level.getBlockEntity(pos) instanceof Lab lab)
            server.openMenu(lab);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    @Override protected List<ItemStack> getDrops(BlockState state,LootParams.Builder ctx) {
        return Portable.drops(super.getDrops(state,ctx),ctx);
    }
    @Override public BlockState playerWillDestroy(Level level,BlockPos pos,BlockState s,Player p) {
        Portable.creative(level,pos,p);
        return super.playerWillDestroy(level,pos,s,p);
    }

    static class Lab extends BaseContainerBlockEntity implements WorldlyContainer,Portable,TreeMenu.Source {
        @Override public boolean canPlaceItem(int slot,ItemStack stack) {
            return false; // Historical stock is withdraw-only.
        }
        // Scope identifies the partial work only. Never restore placer, permissions or team data.
        private static CompoundTag partial(CompoundTag src) {
            var out=new CompoundTag();
            if(src.hasUUID("owner") && (src.getInt("elapsed")>0 || Work.fraction(src)>0 || src.getInt("stage")>0) &&
               ResourceLocation.tryParse(src.getString("current"))!=null) {
                out.putUUID("owner",src.getUUID("owner"));
                out.putString("current",src.getString("current"));
                out.putString("part",src.contains("part")?src.getString("part"):Rules.DEFAULT.toString());
                out.putInt("elapsed",src.getInt("elapsed"));
                if(Work.fraction(src)>0) out.putInt("fraction",Work.fraction(src));
                if(src.contains("stage")) {
                    out.putInt("stage",src.getInt("stage"));
                    out.putString("option",src.getString("option"));
                    out.putString("signature",src.getString("signature"));
                }
            }
            return out;
        }
        public CompoundTag packLocal(HolderLookup.Provider access) {
            var data=Portable.save(items,access);
            var active=partial(timer);
            if(!active.isEmpty()) data.put("timer",active);
            return data;
        }
        public void restoreLocal(CompoundTag tag,HolderLookup.Provider access) {
            if(tag.isEmpty())return;
            ContainerHelper.loadAllItems(tag,items,access);
            timer=partial(tag.getCompound("timer"));
            setChanged();
        }
        private static final int[] SLOTS = {};
        private NonNullList<ItemStack> items = NonNullList.withSize(9,ItemStack.EMPTY);
        UUID placer;
        CompoundTag timer = new CompoundTag();
        long lastPress = Long.MIN_VALUE;
        public void reopen(net.minecraft.server.level.ServerPlayer player) {
            player.openMenu(MenuTransition.from(player.containerMenu,this));
        }
        public boolean manual() { return getBlockState().is(TABLE.get()); }

        Lab(BlockPos pos,BlockState state) { super(TYPE.get(),pos,state); }
        @Override public int getContainerSize() { return 9; }
        @Override protected NonNullList<ItemStack> getItems() { return items; }
        @Override protected void setItems(NonNullList<ItemStack> value) { items = value; }
        @Override protected Component getDefaultName() { return Component.translatable(manual() ? "block.tsuresearch.desk" : "block.tsuresearch.laboratory"); }
        @Override public void writeClientSideData(AbstractContainerMenu menu,net.minecraft.network.RegistryFriendlyByteBuf buf) {
            if(menu instanceof DeskMenu desk) {
                var ids=desk.names;
                // Keep equipment usable even if a huge pack exceeds the tree payload budget.
                if(ids.stream().mapToLong(id->id.toString().length()+5L).sum()>TreeMenu.MAX_BYTES) ids=List.of();
                buf.writeCollection(ids,net.minecraft.network.FriendlyByteBuf::writeResourceLocation);
            }
        }
        @Override protected AbstractContainerMenu createMenu(int id,Inventory inv) { return new DeskMenu(id,inv,this,!manual()); }
        @Override public int[] getSlotsForFace(Direction side) { return SLOTS; }
        @Override public boolean canTakeItemThroughFace(int slot,ItemStack stack,Direction side) { return false; }
        @Override public boolean canPlaceItemThroughFace(int slot,ItemStack stack,Direction side) {
            return false; // Neither the controller nor the desk is a hopper port.
        }
        public boolean accepts(Container inlet,int slot, ItemStack stack) {
            if(!isEmpty() || !(this instanceof Mechanical machine)) return false;
            var discipline=field(Engineering.modules(machine));
            if(discipline==null) return false;
            // Once a staged job has started, keep freed ports for its own ingredients.
            if(timer.contains("stage") && getLevel() instanceof ServerLevel level) {
                var team=Ownership.machine(machine,placer);
                if(team!=null) {
                    var state=Progress.get(level);
                    var job=Work.select(state,team,discipline,Rules.RC1);
                    if(job!=null) {
                        var step=Work.preview(state,timer,team,job,inlet);
                        if(step.locked()) return fits(inlet,slot,stack,step.option().packs().getOrDefault(stack.getItem(),0));
                    }
                }
            }
            // A fast input must not fill every free slot before the second pack arrives.
            var item = stack.getItem();
            int max = 0;
            for (var id : Rules.technologies()) {
                var tech=Rules.get(id);
                if(!tech.allows(Rules.RC1)) continue;
                for (var part : tech.parts())
                    if (part.accepts(discipline,Rules.RC1))
                        for(var option:part.cost().options()) max=Math.max(max,option.packs().getOrDefault(item,0));
            }
            return fits(inlet,slot,stack,max);
        }
        static boolean fits(Container inlet,int slot,ItemStack stack,int max) {
            var item=stack.getItem();
            if (max == 0) return false;
            if (inlet.getItem(slot).is(item)) return true;
            int slots = Math.ceilDiv(max,stack.getMaxStackSize());
            for (int i=0;i<inlet.getContainerSize();i++) if (inlet.getItem(i).is(item) && --slots == 0) return false;
            return true;
        }

        @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider access) {
            super.saveAdditional(tag,access);
            ContainerHelper.saveAllItems(tag,items,access);
            if (placer != null) tag.putUUID("placer",placer);
            tag.put("timer",timer.copy());
        }
        @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider access) {
            super.loadAdditional(tag,access);
            items.clear();
            ContainerHelper.loadAllItems(tag,items,access);
            placer = tag.hasUUID("placer") ? tag.getUUID("placer") : null;
            timer = tag.getCompound("timer").copy();
            if (!tag.contains("timer") && tag.hasUUID("owner")) {
                timer.putUUID("owner",tag.getUUID("owner"));
                timer.putString("current",tag.getString("current"));
                timer.putInt("elapsed",tag.getInt("elapsed"));
            }
        }

        void tick(ServerLevel level) {} // The desk only works on manual pulses.
    }

    static final class Mechanical extends Lab implements MachineController {
        private final AssemblyFeedback feedback = new AssemblyFeedback();
        Controller.Watch watch;
        boolean checkOnLoad=true;
        UUID serial=UUID.randomUUID();
        @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider access) {
            super.saveAdditional(tag,access);
            tag.putUUID("installation",serial);
        }
        ModuleSnapshot installed;
        // Only the visual state travels to tracking clients, never inventory, owner or timers.
        Display display=Display.OFF;
        long started, phase;
        @Override public net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket getUpdatePacket() {
            return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
        }
        @Override public CompoundTag getUpdateTag(HolderLookup.Provider access) {
            return display.packet();
        }
        @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider access) {
            if(tag.contains("camera") && level!=null && level.isClientSide) {
                long now=level.getGameTime();
                if(display.camera()==2) phase+=now-started;
                started=now;
                display=Display.read(tag);
                return;
            }
            super.loadAdditional(tag,access);
            if(tag.hasUUID("installation")) serial=tag.getUUID("installation");
        }
        WorkResult last = new WorkResult(WorkResult.State.IDLE,0);

        Mechanical(BlockPos p,BlockState s) { super(p,s); }
        @Override public FixedLayout layout() {
            return mechanicalLayout(getBlockState());
        }
        // Before 0.3.1 the controller held all packs. Commit only into an empty inlet;
        // never merge with an occupied port or use legacy storage to pay a cycle.
        void migrate(Container input) {
            if(isEmpty() || !input.isEmpty())return;
            int dest=0;
            for(int i=0;i<9 && dest<input.getContainerSize();i++) {
                if(!getItem(i).isEmpty())input.setItem(dest++,removeItemNoUpdate(i));
            }
            setChanged();
            input.setChanged();
        }
        private int drive(ServerLevel level,boolean demand) {
            var op=Engineering.operate(this,demand);
            installed=op.modules();
            last=op.result();
            // The structure was validated before port arbitration and kinetic checks.
            var status=switch(last.state()) {
                case UNLOADED -> Status.UNLOADED;
                case INCOMPLETE,MISSING_PORT,EXTRA_PORT,MISSING_DRIVE,MISSING_MODULE,OBSTRUCTED -> Status.INVALID;
                case BUSY,IDLE,STOPPED,OVERLOADED,TOO_SLOW,RUNNING,ALREADY_TICKED -> Status.VALID;
            };
            int next=last.state()==WorkResult.State.RUNNING ? 2 : status==Status.VALID ? 1 : 0;
            var snapshot=Display.of(next,field(installed));
            if(!display.equals(snapshot)) {
                display=snapshot;
                level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),Block.UPDATE_CLIENTS);
            }
            if(status==Status.VALID) watch=null;
            else {
                if(watch==null) Controller.watch(level,this);
                // No sound for a delayed recognition after an unknown interval.
                if(watch.unavailable()) status=Status.UNLOADED;
            }
            feedback.observe(level,Controller.plan(getBlockState()),getBlockPos(),getBlockState().getValue(HORIZONTAL_FACING),status);
            return last.work();
        }
        @Override void tick(ServerLevel level) {
            if(checkOnLoad) {
                checkOnLoad=false;
                // Recover a complete build saved before the polling interval elapsed.
                // Never reinterpret a partial build from hints during ordinary loading.
                Controller.choose(level,this,false);
            }
            if(watch!=null) Controller.watch(level,this);
            var discipline=field(Engineering.modules(this));
            var input=discipline==null ? null : Engineering.input(this);
            if(input!=null) migrate(input);
            if(input==null || !isEmpty()) {
                drive(level,false);
                return;
            }
            var team=Ownership.machine(this,placer);
            if(Work.modular(Progress.get(level),timer,team,input,discipline,demand -> {
                int work=drive(level,demand>0);
                return work>0 && discipline.equals(field(installed)) && !isRemoved()
                    && Objects.equals(team,Ownership.machine(this,placer)) ? installed.count() : 0;
            },()->Service.earned(level,this,team,discipline))) setChanged();
        }
    }
}
