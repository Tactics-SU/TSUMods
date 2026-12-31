package dk.trains;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.actors.psi.PortableStorageInterfaceBlock;
import com.simibubi.create.content.contraptions.actors.psi.PortableStorageInterfaceMovement;
import com.simibubi.create.AllItems;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import com.simibubi.create.AllBlockEntityTypes;
import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.simibubi.create.api.behaviour.movement.MovementBehaviour;
import com.simibubi.create.content.decoration.slidingDoor.SlidingDoorBlock;
import com.simibubi.create.content.decoration.slidingDoor.SlidingDoorMovementBehaviour;
import com.simibubi.create.content.contraptions.behaviour.DoorMovingInteraction;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.neoforge.event.BlockEntityTypeAddBlocksEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import com.simibubi.create.api.contraption.BlockMovementChecks;
import com.simibubi.create.content.trains.bogey.AbstractBogeyBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod("tsutrains")
public class Trains {
    static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("tsutrains");
    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("tsutrains");
    static final java.util.function.Supplier<SlidingDoorBlock> DOOR = BLOCKS.register("integrated_door",
            () -> new IntegratedDoor(BlockBehaviour.Properties.of().strength(2, 1200).noOcclusion().noLootTable()));

    static final java.util.function.Supplier<ServiceDoor> SERVICE = BLOCKS.register("service_door",
            () -> new ServiceDoor(BlockBehaviour.Properties.of().strength(2, 1200).noOcclusion().noLootTable()));
    static final java.util.function.Supplier<PassengerSeat> PASSENGER_SEAT = BLOCKS.register("passenger_seat",
            () -> new PassengerSeat(BlockBehaviour.Properties.of().strength(2, 1200).noOcclusion().noLootTable()));
    static final java.util.function.Supplier<DriverSeat> DRIVER = BLOCKS.register("driver_seat",
            () -> new DriverSeat(BlockBehaviour.Properties.of().strength(2, 1200).noOcclusion().noLootTable()));
    static final java.util.function.Supplier<CabConsole> CONSOLE = BLOCKS.register("cab_console",
            () -> new CabConsole(BlockBehaviour.Properties.of().strength(2, 1200).noOcclusion().noLootTable()));

    public static final java.util.function.Supplier<PortableStorageInterfaceBlock> CARGO_PORT =
            BLOCKS.registerBlock("cargo_port", PortableStorageInterfaceBlock::forItems,
                    BlockBehaviour.Properties.of().strength(2, 1200).noOcclusion().noLootTable());

    public static final java.util.function.Supplier<PortableStorageInterfaceBlock> FLUID_PORT =
            BLOCKS.registerBlock("fluid_port", PortableStorageInterfaceBlock::forFluids,
                    BlockBehaviour.Properties.of().strength(2, 1200).noOcclusion().noLootTable());

    static final java.util.function.Supplier<Battery> CELL = BLOCKS.registerBlock("battery_cell", Battery::new,
            BlockBehaviour.Properties.of().strength(2,1200).noOcclusion().noLootTable());
    static final java.util.function.Supplier<Goods> HOLD = BLOCKS.registerBlock("goods_hold", Goods::new,
            BlockBehaviour.Properties.of().strength(2,1200).noOcclusion().noLootTable());
    static final java.util.function.Supplier<Bin> BIN = BLOCKS.registerBlock("cargo_bin", Bin::new,
            BlockBehaviour.Properties.of().strength(2,1200).noOcclusion().noLootTable());
    static final java.util.function.Supplier<Vessel> VESSEL = BLOCKS.registerBlock("vessel", Vessel::new,
            BlockBehaviour.Properties.of().strength(2,1200).noOcclusion().noLootTable());
    static final java.util.function.Supplier<Gauge> GAUGE = BLOCKS.registerBlock("tank_gauge", Gauge::new,
            BlockBehaviour.Properties.of().strength(2,1200).noOcclusion().noLootTable());
    static final DeferredRegister<net.minecraft.world.level.block.entity.BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(net.minecraft.core.registries.Registries.BLOCK_ENTITY_TYPE,"tsutrains");
    static final java.util.function.Supplier<net.minecraft.world.level.block.entity.BlockEntityType<Gauge.Meter>> METER =
            ENTITIES.register("tank_gauge", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(Gauge.Meter::new,GAUGE.get()).build(null));

    static final java.util.function.Supplier<net.minecraft.world.level.block.entity.BlockEntityType<Vessel.Tank>> TANK =
            ENTITIES.register("vessel", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(Vessel.Tank::new,VESSEL.get()).build(null));

    static final java.util.function.Supplier<net.minecraft.world.level.block.entity.BlockEntityType<Bin.Store>> STORE =
            ENTITIES.register("cargo_bin", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(Bin.Store::new,BIN.get()).build(null));

    static final java.util.function.Supplier<net.minecraft.world.level.block.entity.BlockEntityType<Goods.Store>> GOODS =
            ENTITIES.register("goods_hold", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(Goods.Store::new,HOLD.get()).build(null));

    static final java.util.function.Supplier<Engine> ENGINE = Stock.DIESEL.block;
    static final java.util.function.Supplier<Item> LOCOMOTIVE = Stock.DIESEL.item;

    static final java.util.function.Supplier<net.minecraft.world.level.block.entity.BlockEntityType<Battery.Store>> BATTERY =
            ENTITIES.register("battery_cell", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder
                    .of(Battery.Store::new,CELL.get()).build(null));

    public Trains(IEventBus bus, net.neoforged.fml.ModContainer container) {
        if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) {
            ClientConfig.register(container);
            NeoForge.EVENT_BUS.addListener(MovingLights::tick);
            ConsoleRenderer.init();
            PortModels.init(bus);
            GaugeRenderer.init(bus);
            BinScreen.init(bus);
            GoodsRenderer.init(bus);
            PaintModels.init(bus);
        }
        bus.addListener((BlockEntityTypeAddBlocksEvent event) ->
                event.modify(AllBlockEntityTypes.PORTABLE_STORAGE_INTERFACE.get(), CARGO_PORT.get()));
        bus.addListener((BlockEntityTypeAddBlocksEvent event) ->
                event.modify(AllBlockEntityTypes.PORTABLE_FLUID_INTERFACE.get(), FLUID_PORT.get()));
        TrainConfig.register(container);
        Works.init(bus);
        Sections.init();
        CargoEngine.init();
        Livery.TYPES.register(bus);
        BLOCKS.register(bus);
        ENTITIES.register(bus);
        Battery.init();
        Goods.init();
        GoodsMenu.init();
        Bin.TYPES.register(bus);
        TankMenu.init(bus);
        BinMenu.MENUS.register(bus);
        ITEMS.register(bus);
        bus.addListener(this::setup);
        bus.addListener((net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() != net.minecraft.world.item.CreativeModeTabs.TOOLS_AND_UTILITIES) return;
            for (Stock variant : Stock.values()) if(variant.available())event.accept(variant.item.get());
            event.accept(Works.ITEM.get());
        });
        NeoForge.EVENT_BUS.addListener(this::protectPart);
        NeoForge.EVENT_BUS.addListener(this::protectControls);
        bus.addListener((BlockEntityTypeAddBlocksEvent event) ->
                event.modify(AllBlockEntityTypes.SLIDING_DOOR.get(), DOOR.get()));
    }

    private static boolean fixed(BlockState floor, BlockState state) {
        if (AllBlocks.BLAZE_BURNER.has(state)) return false;
        return Engine.mounted(floor,state);
    }

    private void protectControls(PlayerInteractEvent.RightClickBlock event) {
        if (event.getItemStack().is(AllItems.WRENCH.get()) &&
                (Cargo.fixed(event.getLevel(), event.getPos(), event.getLevel().getBlockState(event.getPos())) ||
                fixed(event.getLevel().getBlockState(event.getPos().below()), event.getLevel().getBlockState(event.getPos()))))
            event.setCanceled(true);
    }

    private void protectPart(BlockEvent.BreakEvent event) {
        var state = event.getState();
        if(state.getBlock() instanceof Engine e && Sections.eligible(e.stock)){
            var start=Engine.origin(state,event.getPos());
            var back=state.getValue(Engine.BACK);
            var layout=Sections.read(event.getLevel(),start,back,null);
            if(layout==null||layout.mixed()){
                if(layout==null||layout.loaded(event.getLevel(),start,back)){
                    event.setCanceled(true);
                    event.getPlayer().displayClientMessage(Component.translatable("message.tsutrains.empty_all"),true);
                }
                return;
            }
        }
        if (state.getBlock() instanceof Engine car && car.stock.battery()
                && Battery.loaded(event.getLevel(),state,event.getPos(),car.stock)) {
            event.setCanceled(true);
            event.getPlayer().displayClientMessage(Component.translatable("message.tsutrains.discharge"),true);
            return;
        }
        if (state.getBlock() instanceof Engine wagon && wagon.stock.freight()
                && (wagon.stock.goods() ? Goods.loaded(event.getLevel(),state,event.getPos(),wagon.stock)
                    : Bin.loaded(event.getLevel(),state,event.getPos(),wagon.stock))) {
            event.setCanceled(true);
            event.getPlayer().displayClientMessage(Component.translatable("message.tsutrains.unload"),true);
            return;
        }
        if (state.getBlock() instanceof Engine body && body.stock.tanker()
                && Cargo.loaded(event.getLevel(), state, event.getPos())) {
            event.setCanceled(true);
            event.getPlayer().displayClientMessage(Component.translatable("message.tsutrains.drain"), true);
            return;
        }
        if (!state.is(DOOR.get()) && !state.is(SERVICE.get())) {
            if (Cargo.fixed(event.getLevel(), event.getPos(), state) || Fitting.equipment(state) && fixed(event.getLevel().getBlockState(event.getPos().below()), state))
                event.setCanceled(true);
            return;
        }
        int height = state.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER ? 2 : 1;
        var floor = event.getLevel().getBlockState(event.getPos().below(height));
        if (Engine.mounted(floor, state)) event.setCanceled(true);
    }

    private void setup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            com.simibubi.create.api.contraption.storage.fluid.MountedFluidStorageType.REGISTRY.register(
                    VESSEL.get(), com.simibubi.create.AllMountedStorageTypes.FLUID_TANK.get());
            BlockMovementChecks.registerAttachedCheck(Engine::attached);
            com.simibubi.create.api.contraption.storage.item.MountedItemStorageType.REGISTRY.register(BIN.get(),Bin.TYPE.get());
            com.simibubi.create.api.contraption.storage.item.MountedItemStorageType.REGISTRY.register(HOLD.get(),Goods.TYPE.get());
            MovingInteractionBehaviour.REGISTRY.register(GAUGE.get(),new Cargo());
            for(var stock:Stock.values()) if(stock.cargo()){
                MovingInteractionBehaviour.REGISTRY.register(stock.block.get(), new Cargo());
                MovingInteractionBehaviour.REGISTRY.register(stock.straight.get(), new Cargo());
            }
            com.simibubi.create.api.contraption.storage.item.MountedItemStorageType.REGISTRY.register(CELL.get(),Battery.TYPE.get());
            MovementBehaviour.REGISTRY.register(FLUID_PORT.get(), new PortableStorageInterfaceMovement());
            MovementBehaviour.REGISTRY.register(CARGO_PORT.get(), new PortableStorageInterfaceMovement());
            MovementBehaviour.REGISTRY.register(CONSOLE.get(), new ConsoleMovement());
            MovingInteractionBehaviour.REGISTRY.register(CONSOLE.get(),
                    new com.simibubi.create.content.contraptions.actors.trainControls.ControlsInteractionBehaviour());
            MovementBehaviour.REGISTRY.register(DOOR.get(), new SlidingDoorMovementBehaviour());
            MovingInteractionBehaviour.REGISTRY.register(SERVICE.get(), new DoorMovingInteraction());
            MovingInteractionBehaviour.REGISTRY.register(DOOR.get(), new DoorMovingInteraction());
        });
    }



    static class Body extends Item {
        final Stock stock;
        Body(Stock stock) {
            super(new Properties().stacksTo(1));
            this.stock = stock;
        }

        @Override public void appendHoverText(net.minecraft.world.item.ItemStack stack,TooltipContext context,
                java.util.List<Component> lines,net.minecraft.world.item.TooltipFlag flag) {
            if(stock.cargo())lines.add(Component.translatable(CargoEngine.straight(stack)?"tsutrains.ends.flat.hint":"tsutrains.ends.slope.hint")
                .withStyle(net.minecraft.ChatFormatting.GOLD));
            if(!Sections.usable(stack))lines.add(Component.translatable("tsutrains.requires_fe").withStyle(net.minecraft.ChatFormatting.RED));
            var layout=Sections.of(stack);
            if(layout!=null)for(int i=0;i<4;i+=layout.joined(i/2)?2:1)
                lines.add(Component.literal((i+1)+(layout.joined(i/2)?"–"+(i+2):"")+" · ")
                    .append(Component.translatable("tsutrains.module."+layout.kind(i))));
            if(!stack.has(Livery.TYPE.get()))return;
            var paint=Livery.of(stack);
            for(int i=0;i<Livery.channels(stock);i++)lines.add(Component.translatable("tsutrains.zone."+i)
                .append(" · ").append(Component.translatable("color.minecraft."+paint.color(i).getName()))
                .withStyle(net.minecraft.ChatFormatting.GRAY));
        }

        @Override public Component getName(net.minecraft.world.item.ItemStack stack){
            return Sections.of(stack)==null?super.getName(stack):Component.translatable("tsutrains.type.7");
        }

        private boolean compatible(BlockState state) {
            return AllBlocks.SMALL_BOGEY.has(state) || Engine.doubleAxle(state);
        }

        private boolean bogey(BlockState state, Direction.Axis axis) {
            return compatible(state) && state.getValue(AbstractBogeyBlock.AXIS) == axis;
        }

        private InteractionResult fail(UseOnContext ctx, String key) {
            if (ctx.getPlayer() != null && !ctx.getLevel().isClientSide)
                ctx.getPlayer().displayClientMessage(Component.translatable("tsutrains." + key), true);
            return InteractionResult.FAIL;
        }

        @Override
        public InteractionResult useOn(UseOnContext ctx) {
            if(!Sections.usable(ctx.getItemInHand()))return fail(ctx,"requires_fe");
            Level level = ctx.getLevel();
            var player = ctx.getPlayer();
            BlockPos first = ctx.getClickedPos();
            BlockState base = level.getBlockState(first);
            if (player == null || !player.mayBuild() || !compatible(base))
                return fail(ctx, "bogeys");
            var axis = base.getValue(AbstractBogeyBlock.AXIS);
            Direction back = Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE);
            int span = 0;
            for (int distance : Layout.FRONTS.keySet()) {
                if (bogey(level.getBlockState(first.relative(back, distance)), axis)) {
                    span = distance;
                    break;
                }
                if (bogey(level.getBlockState(first.relative(back.getOpposite(), distance)), axis)) {
                    span = distance;
                    back = back.getOpposite();
                    break;
                }
            }
            if (span == 0) return fail(ctx, "bogeys");
            int front = Layout.FRONTS.get(span);
            BlockPos origin = first.relative(back, -front).relative(back.getClockWise(), -Layout.CENTER);
            var paint=Livery.of(ctx.getItemInHand());
            var layout=Sections.of(ctx.getItemInHand());
            boolean straight=CargoEngine.straight(ctx.getItemInHand());
            var plan = new java.util.LinkedHashMap<BlockPos, BlockState>();
            for (int i = 0; i < Layout.LENGTH; i++) {
                for (int j = 0; j < Layout.WIDTH; j++) {
                    BlockPos pos = origin.relative(back, i).relative(back.getClockWise(), j);
                    boolean pivot = j == Layout.CENTER && (i == front || i == front + span);
                    if (level.getBlockState(pos).getBlock() instanceof AbstractBogeyBlock && !pivot)
                        return fail(ctx, "bogeys");
                    (layout==null?stock:layout.at(i/Sections.STEP)).block.get().column(plan, pos, back, i, j, paint, straight);
                    if (pivot) plan.remove(pos);
                    if (player.isShiftKeyDown() && stock.lowRoofSeries() && stock.powered()
                            && i == stock.profile.driver() && j == Layout.CENTER)
                        plan.remove(pos.above(2));
                }
            }
            for (var pos : plan.keySet()) {
                if (level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos)
                        || !level.hasChunkAt(pos) || !level.mayInteract(player, pos)
                        || !level.isEmptyBlock(pos) || !level.isUnobstructed(null,
                        net.minecraft.world.phys.shapes.Shapes.create(new AABB(pos))))
                    return fail(ctx, "space");
            }
            if (!level.isClientSide) {
                for (var entry : plan.entrySet()) {
                    if (!level.setBlockAndUpdate(entry.getKey(), entry.getValue())) {
                        for (var p : plan.reversed().keySet())
                            if (level.getBlockState(p) == plan.get(p)) level.removeBlock(p, false);
                        return fail(ctx, "space");
                    }
                }
                if (stock.powered()) {
                    Engine.style(level, first);
                    Engine.style(level, first.relative(back, span));
                }
                ctx.getItemInHand().consume(1, player);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
    }
}
