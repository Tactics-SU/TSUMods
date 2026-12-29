package dk.trains;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import com.simibubi.create.AllBlockEntityTypes;
import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.simibubi.create.api.behaviour.movement.MovementBehaviour;
import com.simibubi.create.content.decoration.slidingDoor.SlidingDoorBlock;
import com.simibubi.create.content.decoration.slidingDoor.SlidingDoorMovementBehaviour;
import com.simibubi.create.content.contraptions.behaviour.DoorMovingInteraction;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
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
    static final java.util.function.Supplier<Deck> DECK = BLOCKS.registerBlock("deck", Deck::new,
            BlockBehaviour.Properties.of().strength(2, 1200).noLootTable());
    static final java.util.function.Supplier<Item> BODY = ITEMS.register("carriage", () -> new Body(false));
    static final java.util.function.Supplier<Item> INTEGRATED = ITEMS.register("integrated_carriage", () -> new Body(true));
    static final java.util.function.Supplier<SlidingDoorBlock> DOOR = BLOCKS.register("integrated_door",
            () -> new IntegratedDoor(BlockBehaviour.Properties.of().strength(2, 1200).noOcclusion().noLootTable()));

    static final java.util.function.Supplier<ServiceDoor> SERVICE = BLOCKS.register("service_door",
            () -> new ServiceDoor(BlockBehaviour.Properties.of().strength(2, 1200).noOcclusion().noLootTable()));
    static final java.util.function.Supplier<DriverSeat> DRIVER = BLOCKS.register("driver_seat",
            () -> new DriverSeat(BlockBehaviour.Properties.of().strength(2, 1200).noOcclusion().noLootTable()));
    static final java.util.function.Supplier<CabConsole> CONSOLE = BLOCKS.register("cab_console",
            () -> new CabConsole(BlockBehaviour.Properties.of().strength(2, 1200).noOcclusion().noLootTable()));

    static final java.util.function.Supplier<Engine> ENGINE = Stock.DIESEL.block;
    static final java.util.function.Supplier<Item> LOCOMOTIVE = Stock.DIESEL.item;

    public Trains(IEventBus bus) {
        if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) ConsoleRenderer.init();
        BLOCKS.register(bus);
        ITEMS.register(bus);
        bus.addListener(this::setup);
        bus.addListener((net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() != net.minecraft.world.item.CreativeModeTabs.TOOLS_AND_UTILITIES) return;
            for (Stock variant : Stock.values()) for (var paint : variant.paints) event.accept(paint.get());
            event.accept(BODY.get());
            event.accept(INTEGRATED.get());
        });
        NeoForge.EVENT_BUS.addListener(this::protectPart);
        NeoForge.EVENT_BUS.addListener(this::protectControls);
        bus.addListener((BlockEntityTypeAddBlocksEvent event) ->
                event.modify(AllBlockEntityTypes.SLIDING_DOOR.get(), DOOR.get()));
    }

    private static boolean fixed(BlockState floor, BlockState state) {
        if (AllBlocks.BLAZE_BURNER.has(state)) return false;
        if (Engine.mounted(floor, state)) return true;
        if (!floor.is(DECK.get()) || !floor.getValue(Deck.INTEGRATED))
            return false;
        var fitting = Fitting.at(floor.getValue(Deck.ROW), floor.getValue(Deck.COL));
        return fitting.raised == floor.getValue(Deck.RAISED) && fitting.accepts(state);
    }

    private void protectControls(PlayerInteractEvent.RightClickBlock event) {
        if (event.getItemStack().is(AllItems.WRENCH.get()) &&
                fixed(event.getLevel().getBlockState(event.getPos().below()), event.getLevel().getBlockState(event.getPos())))
            event.setCanceled(true);
    }

    private void protectPart(BlockEvent.BreakEvent event) {
        var state = event.getState();
        if (!state.is(DOOR.get()) && !state.is(SERVICE.get())) {
            if (Fitting.equipment(state) && fixed(event.getLevel().getBlockState(event.getPos().below()), state))
                event.setCanceled(true);
            return;
        }
        int height = state.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER ? 2 : 1;
        var floor = event.getLevel().getBlockState(event.getPos().below(height));
        if (Engine.mounted(floor, state) || floor.is(DECK.get()) && floor.getValue(Deck.INTEGRATED)) event.setCanceled(true);
    }

    private void setup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            BlockMovementChecks.registerAttachedCheck(Engine::attached);
            BlockMovementChecks.registerAttachedCheck(Deck::attached);
            MovementBehaviour.REGISTRY.register(CONSOLE.get(), new ConsoleMovement());
            MovingInteractionBehaviour.REGISTRY.register(CONSOLE.get(),
                    new com.simibubi.create.content.contraptions.actors.trainControls.ControlsInteractionBehaviour());
            MovementBehaviour.REGISTRY.register(DOOR.get(), new SlidingDoorMovementBehaviour());
            MovingInteractionBehaviour.REGISTRY.register(SERVICE.get(), new DoorMovingInteraction());
            MovingInteractionBehaviour.REGISTRY.register(DOOR.get(), new DoorMovingInteraction());
        });
    }



    static class Body extends Item {
        private final boolean integrated;

        private final Stock stock;

        private final int paint;
        Body(boolean integrated) { this(integrated, null, 0); }
        Body(Stock stock, int paint) { this(true, stock, paint); }

        Body(boolean integrated, Stock stock, int paint) {
            super(new Properties().stacksTo(1));
            this.integrated = integrated;
            this.stock = stock;
            this.paint = paint;
        }

        private boolean compatible(BlockState state) {
            return AllBlocks.SMALL_BOGEY.has(state) || stock != null && Engine.doubleAxle(state);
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
            // Preserve the original 4/18 layout for a 14-block span.
            int front = Layout.FRONTS.get(span);
            BlockPos origin = (stock == null ? first.above() : first).relative(back, -front).relative(back.getClockWise(), -Layout.CENTER);
            var plan = new java.util.LinkedHashMap<BlockPos, BlockState>();
            for (int i = 0; i < Layout.LENGTH; i++) {
                for (int j = 0; j < Layout.WIDTH; j++) {
                    BlockPos pos = origin.relative(back, i).relative(back.getClockWise(), j);
                    boolean pivot = j == Layout.CENTER && (i == front || i == front + span);
                    if (stock == null && !pivot
                            && level.getBlockState(pos.below()).getBlock() instanceof AbstractBogeyBlock)
                        return fail(ctx, "bogeys");
                    if (stock != null) {
                        if (level.getBlockState(pos).getBlock() instanceof AbstractBogeyBlock && !pivot)
                            return fail(ctx, "bogeys");
                        stock.block.get().column(plan, pos, back, i, j, paint);
                        if (pivot) plan.remove(pos);
                        if (player.isShiftKeyDown() && stock.lowRoofSeries() && stock.powered()
                                && i == stock.profile.driver() && j == Layout.CENTER)
                            plan.remove(pos.above(2));
                        continue;
                    }
                    plan.put(pos, DECK.get().defaultBlockState().setValue(Deck.BACK, back)
                            .setValue(Deck.ROW, i).setValue(Deck.COL, j).setValue(Deck.INTEGRATED, integrated));
                    var fitting = Fitting.at(i, j);
                    boolean fixed = integrated && !(fitting == Fitting.DRIVER && player.isShiftKeyDown());
                    if (fitting.raised)
                        plan.put(pos.above(), plan.get(pos).setValue(Deck.RAISED, true).setValue(Deck.INTEGRATED, fixed));
                    if (fixed && fitting != Fitting.NONE)
                        plan.put(pos.above(fitting.raised ? 2 : 1), fitting.builtIn(back));
                    if (integrated && Deck.doorSlot(i, j)) {
                        Direction facing = j == 0 ? back.getClockWise() : back.getCounterClockWise();
                        Direction partner = i % 2 == 1 ? back : back.getOpposite();
                        var hinge = facing.getClockWise() == partner ? DoorHingeSide.LEFT : DoorHingeSide.RIGHT;
                        var leaf = DOOR.get().defaultBlockState().setValue(DoorBlock.FACING, facing)
                                .setValue(DoorBlock.HINGE, hinge).setValue(SlidingDoorBlock.VISIBLE, true);
                        plan.put(pos.above(), leaf.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
                        plan.put(pos.above(2), leaf.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
                    }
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
                if (stock != null && stock.powered()) {
                    Engine.style(level, first);
                    Engine.style(level, first.relative(back, span));
                }
                ctx.getItemInHand().consume(1, player);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
    }
}
