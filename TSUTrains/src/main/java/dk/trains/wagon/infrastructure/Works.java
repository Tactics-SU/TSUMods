package dk.trains.wagon.infrastructure;

import dk.trains.readout.presentation.internal.WorkbenchView;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

public final class Works extends Block implements EntityBlock {
    public static final DirectionProperty FRONT = BlockStateProperties.HORIZONTAL_FACING;
    static final IntegerProperty PART = IntegerProperty.create("part", 0, 2);
    static final int CENTER = 1;
    private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 12, 16);
    static final Supplier<Works> BLOCK =
            Trains.BLOCKS.registerBlock(
                    "workbench",
                    Works::new,
                    Properties.of()
                            .strength(3, 6)
                            .noOcclusion()
                            .sound(SoundType.METAL)
                            .pushReaction(PushReaction.BLOCK));
    public static final Supplier<BlockItem> ITEM =
            Trains.ITEMS.registerSimpleBlockItem("workbench", BLOCK);
    public static final Supplier<MenuType<Menu>> TYPE =
            BinMenu.MENUS.register(
                    "workbench",
                    () ->
                            IMenuTypeExtension.create(
                                    (id, inv, buf) ->
                                            new Menu(id, inv, ContainerLevelAccess.NULL)));
    static final DeferredRegister<RecipeSerializer<?>> RECIPES =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, "tsutrains");

    static void init(IEventBus bus) {
        if (Menu.hasMe()) {
            WorksSupply.init(bus);
        }
        Assembly.TYPES.register(bus);
        RECIPES.register(bus);
    }

    public static final Supplier<BlockEntityType<Display>> DISPLAY =
            Trains.ENTITIES.register(
                    "workbench",
                    () -> BlockEntityType.Builder.of(Display::create, BLOCK.get()).build(null));

    Works(Properties props) {
        super(props);
        registerDefaultState(
                defaultBlockState().setValue(FRONT, Direction.NORTH).setValue(PART, CENTER));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FRONT, PART);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        var state = defaultBlockState().setValue(FRONT, ctx.getHorizontalDirection().getOpposite());
        var level = ctx.getLevel();
        var player = ctx.getPlayer();
        var collision = player == null ? CollisionContext.empty() : CollisionContext.of(player);
        for (int offset = -1; offset <= 1; offset += 2) {
            BlockPos side = at(ctx.getClickedPos(), state, offset);
            if (!level.getWorldBorder().isWithinBounds(side)
                    || !level.hasChunkAt(side)
                    || !level.getBlockState(side)
                            .canBeReplaced(BlockPlaceContext.at(ctx, side, ctx.getClickedFace()))
                    || !level.isUnobstructed(state, side, collision)
                    || player != null
                            && (!level.mayInteract(player, side)
                                    || !player.mayUseItemAt(
                                            side, ctx.getClickedFace(), ctx.getItemInHand()))) {
                return null;
            }
        }
        return state;
    }

    private static BlockPos at(BlockPos pos, BlockState state, int offset) {
        return pos.relative(state.getValue(FRONT).getClockWise(), offset);
    }

    static BlockPos center(BlockPos pos, BlockState state) {
        return at(pos, state, CENTER - state.getValue(PART));
    }

    @Override
    public void setPlacedBy(
            Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        if (level.isClientSide) {
            return;
        }
        for (int offset = -1; offset <= 1; offset++) {
            var cell = at(pos, state, offset);
            if (offset != 0) {
                level.setBlock(cell, state.setValue(PART, CENTER + offset), UPDATE_ALL);
            }
            if (placer instanceof Player p
                    && level.getBlockEntity(cell) instanceof Display display) {
                display.owner(p);
            }
        }
    }

    @Override
    protected void onRemove(
            BlockState state, Level level, BlockPos pos, BlockState replacement, boolean moving) {
        super.onRemove(state, level, pos, replacement, moving);
        if (level.isClientSide || replacement.is(this)) {
            return;
        }
        var origin = center(pos, state);
        // Only the directly broken block rolls loot. Removing the rest must not touch adjacent
        // benches.
        for (int part = 0; part < 3; part++) {
            if (part == state.getValue(PART)) {
                continue;
            }
            var other = at(origin, state, part - CENTER);
            if (level.getBlockState(other) == state.setValue(PART, part)) {
                level.removeBlock(other, false);
            }
        }
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FRONT, rotation.rotate(state.getValue(FRONT)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return mirror == Mirror.NONE
                ? state
                : state.rotate(mirror.getRotation(state.getValue(FRONT)))
                        .setValue(PART, 2 - state.getValue(PART));
    }

    @Override
    protected VoxelShape getShape(
            BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(PART) == CENTER || Menu.hasMe() ? Display.create(pos, state) : null;
    }

    public static class Display extends BlockEntity {
        static Display create(BlockPos pos, BlockState state) {
            return Menu.hasMe() ? WorksSupply.create(pos, state) : new Display(pos, state);
        }

        void owner(Player player) {}

        private int connections;

        protected final boolean updateConnections(int mask) {
            if (mask == connections) {
                return false;
            }
            connections = mask;
            return true;
        }

        public int connectionMask() {
            return connections;
        }

        public boolean connected(Direction side) {
            return (connections & (1 << side.ordinal())) != 0;
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider lookup) {
            var tag = saveWithoutMetadata(lookup);
            tag.putInt("Connections", connections);
            return tag;
        }

        private ItemStack sample = ItemStack.EMPTY;

        public ItemStack sample() {
            return sample.copy();
        }

        Display(BlockPos pos, BlockState state) {
            super(DISPLAY.get(), pos, state);
        }

        void show(ItemStack output) {
            // Only keep the visual configuration. Never retain cargo or a usable inventory slot.
            var layout = Sections.of(output);
            sample =
                    CargoEngine.shape(
                            Livery.of(output)
                                    .apply(
                                            layout == null
                                                    ? stock(output).item.get().getDefaultInstance()
                                                    : layout.item()),
                            CargoEngine.straight(output));
            setChanged();
            if (level != null) {
                level.sendBlockUpdated(
                        worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
            }
        }

        @Override
        public ClientboundBlockEntityDataPacket getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider lookup) {
            super.saveAdditional(tag, lookup);
            if (!sample.isEmpty()) {
                tag.put("Display", sample.save(lookup));
            }
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider lookup) {
            super.loadAdditional(tag, lookup);
            connections = tag.getInt("Connections");
            var item = ItemStack.parseOptional(lookup, tag.getCompound("Display"));
            sample = stock(item) == null ? ItemStack.EMPTY : item;
        }
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level world, BlockPos pos, Player player, BlockHitResult hit) {
        var origin = center(pos, state);
        if (!world.isClientSide
                && !player.isSpectator()
                && world.getBlockEntity(origin) instanceof Display) {
            player.openMenu(
                    new SimpleMenuProvider(
                            (id, inv, p) ->
                                    new Menu(id, inv, ContainerLevelAccess.create(world, origin)),
                            getName()));
        }
        return InteractionResult.sidedSuccess(world.isClientSide);
    }

    public static Stock stock(ItemStack stack) {
        return stack.getItem() instanceof WagonItem b ? b.stock : null;
    }

    public static final class Menu extends AbstractContainerMenu implements WorkbenchView {
        public static boolean hasMe() {
            var mods = ModList.get();
            return mods.isLoaded("ae2");
        }

        public Status status() {
            return Status.values()[config.get(8)];
        }

        private static final int[][] PALETTES = {
            {14, 4, 0, 7, 14},
            {11, 3, 0, 8, 11},
            {13, 4, 12, 7, 13},
            {15, 14, 8, 7, 15},
            {0, 9, 11, 8, 9}
        };
        private final SimpleContainer input = new SimpleContainer(1);

        @Override
        public boolean fresh() {
            return input.isEmpty();
        }

        @Override
        public boolean wireless() {
            return hasMe() && ModList.get().isLoaded("ae2wtlib");
        }

        @Override
        public int paletteCount() {
            return PALETTES.length;
        }

        @Override
        public DyeColor preset(int index, int channel) {
            return DyeColor.byId(PALETTES[index][channel]);
        }

        @Override
        public List<List<Stock>> groups() {
            return GROUPS;
        }

        private static final List<List<Stock>> GROUPS =
                List.of(
                        List.of(Stock.FRONT_DIESEL, Stock.DIESEL),
                        List.of(Stock.COACH),
                        List.of(Stock.TRAM),
                        List.of(Stock.BOXCAR, Stock.BOX_TWIN, Stock.BOX_QUAD),
                        List.of(Stock.TANKER, Stock.TWIN, Stock.QUAD),
                        List.of(Stock.BATTERY, Stock.BATTERY_TWIN, Stock.BATTERY_QUAD),
                        List.of(Stock.GOODS, Stock.GOODS_TWIN, Stock.GOODS_QUAD));

        @Override
        public ItemStack sectionIcon(int section) {
            return CargoEngine.shape(
                    layout().at(section).item.get().getDefaultInstance(), straight());
        }

        @Override
        public int wholeButton(int kind) {
            return switch (kind) {
                case 0 -> Stock.TANKER.ordinal();
                case 1 -> Stock.BOXCAR.ordinal();
                case 2 -> Stock.GOODS.ordinal();
                default -> Stock.BATTERY.ordinal();
            };
        }

        final Inventory inventory;
        final ContainerLevelAccess access;
        // Up to four nine-ingredient recipes plus four paint channels.
        private static final int MAX_PARTS = 40;
        private final SimpleContainerData config = new SimpleContainerData(10 + MAX_PARTS);

        interface Supply {
            boolean consume();

            Status request(Assembly.Bill bill);
        }

        record Purchase(Assembly.Bill bill, Supply supply, List<Integer> wiredCounts) {}

        private void refreshSupply() {
            var estimate = estimatePurchase();
            config.set(9, estimate.supply() == null ? 0 : 1);
            for (int i = 0; i < MAX_PARTS; i++) {
                config.set(
                        10 + i,
                        i < estimate.wiredCounts().size() ? estimate.wiredCounts().get(i) : 0);
            }
        }

        private long nextCheck;
        private long quotedTick = Long.MIN_VALUE;
        private Assembly.Bill preview;

        public Assembly.Bill preview() {
            long tick = inventory.player.level().getGameTime();
            if (preview == null || quotedTick != tick) {
                preview = cost();
                quotedTick = tick;
            }
            return preview;
        }

        public boolean wired() {
            return config.get(9) != 0;
        }

        public int wiredCount(int i) {
            return config.get(10 + i);
        }

        @Override
        public void broadcastChanges() {
            var level = inventory.player.level();
            if (!level.isClientSide && hasMe() && level.getGameTime() >= nextCheck) {
                refreshSupply();
                nextCheck = level.getGameTime() + TrainConfig.refresh();
            }
            super.broadcastChanges();
        }

        Menu(int id, Inventory inv, ContainerLevelAccess access) {
            super(TYPE.get(), id);
            this.inventory = inv;
            this.access = access;
            addSlot(
                    new Slot(input, 0, 9, 119) {
                        @Override
                        public boolean mayPlace(ItemStack stack) {
                            return Sections.usable(stack);
                        }
                    });
            for (int r = 0; r < 3; r++) {
                for (int i = 0; i < 9; i++) {
                    addSlot(new Slot(inv, 9 + r * 9 + i, 9 + i * 18, 148 + r * 18));
                }
            }
            for (int i = 0; i < 9; i++) {
                addSlot(new Slot(inv, i, 9 + i * 18, 206));
            }
            addDataSlots(config);
            select(Stock.FRONT_DIESEL, Livery.FACTORY);
            input.addListener(
                    c -> {
                        nextCheck = 0;
                        config.set(8, 0);
                        var s = c.getItem(0);
                        if (Sections.usable(s)) {
                            select(stock(s), Livery.of(s));
                            config.set(7, CargoEngine.straight(s) ? 1 : 0);
                            var layout = Sections.of(s);
                            config.set(6, layout == null ? 0 : layout.code() + 1);
                        }
                    });
        }

        @Override
        public boolean stillValid(Player player) {
            return !player.isSpectator() && stillValid(access, player, BLOCK.get());
        }

        @Override
        public void removed(Player player) {
            super.removed(player);
            if (!player.level().isClientSide) {
                clearContainer(player, input);
            }
        }

        @Override
        public ItemStack quickMoveStack(Player p, int index) {
            if (p != inventory.player || index < 0 || index >= slots.size() || !stillValid(p)) {
                return ItemStack.EMPTY;
            }
            Slot slot = slots.get(index);
            var stack = slot.getItem();
            if (stack.isEmpty()) {
                return ItemStack.EMPTY;
            }
            var copy = stack.copy();
            if (!moveItemStackTo(stack, index == 0 ? 1 : 0, index == 0 ? 37 : 1, index == 0)) {
                return ItemStack.EMPTY;
            }
            if (stack.isEmpty()) {
                slot.setByPlayer(ItemStack.EMPTY);
            } else {
                slot.setChanged();
            }
            return copy;
        }

        public Stock selected() {
            return Stock.values()[config.get(0)];
        }

        public Livery paint() {
            var l = Livery.FACTORY;
            for (int i = 0; i < Livery.channels(selected()); i++) {
                l = l.with(i, DyeColor.byId(config.get(i + 1)));
            }
            return l;
        }

        private void select(Stock stock, Livery paint) {
            config.set(0, stock.ordinal());
            for (int i = 0; i < 5; i++) {
                config.set(i + 1, paint.color(i).getId());
            }
        }

        public Sections layout() {
            return config.get(6) == 0 ? null : new Sections(config.get(6) - 1);
        }

        public boolean straight() {
            return selected().cargo() && config.get(7) == 1;
        }

        public boolean configurable() {
            return input.isEmpty() || stock(input.getItem(0)).cargo();
        }

        private ItemStack targetBody() {
            var layout = layout();
            return CargoEngine.shape(
                    layout == null ? selected().item.get().getDefaultInstance() : layout.item(),
                    straight());
        }

        ItemStack result() {
            var in = input.getItem(0);
            var target = targetBody();
            if (in.isEmpty()) {
                return paint().apply(target);
            }
            var out = in.transmuteCopy(target.getItem(), 1);
            out.remove(Sections.TYPE.get());
            var layout = Sections.of(target);
            if (layout != null) {
                out.set(Sections.TYPE.get(), layout.code());
            }
            return CargoEngine.shape(paint().apply(out), straight());
        }

        private Assembly recipe(Stock type, boolean flat) {
            if (!type.available()) {
                return null;
            }
            var id =
                    ResourceLocation.fromNamespaceAndPath(
                            "tsutrains", (flat ? "straight/" : "") + type.id);
            var holder = inventory.player.level().getRecipeManager().byKey(id);
            if (holder.isEmpty()
                    || !(holder.get().value() instanceof Assembly r)
                    || CargoEngine.straight(r.result()) != flat
                    || stock(r.result()) != type
                    || r.areas().size() != Livery.channels(type)) {
                return null;
            }
            return r;
        }

        // Sum quarter shares before rounding so common chassis parts are paid for once.
        private Assembly combined(Stock type, Sections layout, boolean flat) {
            if (layout == null) {
                return recipe(type, flat);
            }
            if (!layout.mixed()) {
                return recipe(layout.at(0), flat);
            }
            var counts = new LinkedHashMap<Ingredient, Integer>();
            long[] area = new long[4];
            for (int i = 0; i < 4; i++) {
                var r = recipe(layout.at(i), flat);
                if (r == null) {
                    return null;
                }
                for (var part : r.parts()) {
                    counts.merge(part.ingredient(), part.count(), Integer::sum);
                }
                for (int j = 0; j < r.areas().size(); j++) {
                    area[j] += r.areas().get(j);
                }
            }
            var parts = new ArrayList<SizedIngredient>();
            counts.forEach(
                    (ingredient, count) ->
                            parts.add(new SizedIngredient(ingredient, Math.ceilDiv(count, 4))));
            return new Assembly(
                    parts,
                    Arrays.stream(area).mapToObj(v -> (int) Math.ceilDiv(v, 4)).toList(),
                    layout.item());
        }

        Assembly.Bill cost() {
            return estimatePurchase().bill();
        }

        private Purchase estimatePurchase() {
            var in = input.getItem(0);
            var player = inventory.player;
            var recipe = combined(selected(), layout(), straight());
            var old =
                    in.isEmpty()
                            ? null
                            : combined(stock(in), Sections.of(in), CargoEngine.straight(in));
            if (recipe == null
                    || !in.isEmpty()
                            && (old == null
                                    || in.getCount() != 1
                                    || stock(in) != selected()
                                            && !(stock(in).cargo() && selected().cargo()))) {
                return new Purchase(
                        new Assembly.Bill(
                                List.of(), java.util.Collections.nCopies(36, 0), List.of(), false),
                        null,
                        List.of());
            }
            var parts = recipe.additionalParts(old);
            var dyes = recipe.dyes(in.isEmpty() ? null : Livery.of(in), paint());
            var target = targetBody();
            boolean valid =
                    in.isEmpty()
                            || !dyes.isEmpty()
                            || stock(in) != stock(target)
                            || !Objects.equals(Sections.of(in), Sections.of(target))
                            || CargoEngine.straight(in) != straight();
            parts.addAll(dyes);
            int[] supplied = new int[parts.size()];
            Supply supply = null;
            if (player.level().isClientSide) {
                for (int i = 0; i < supplied.length; i++) {
                    supplied[i] = wiredCount(i);
                }
            } else if (hasMe() && player instanceof ServerPlayer server) {
                supply =
                        access.evaluate(
                                        (level, pos) ->
                                                Optional.ofNullable(
                                                        WorksSupply.plan(
                                                                server,
                                                                level.getBlockEntity(pos),
                                                                parts,
                                                                supplied)))
                                .orElse(Optional.empty())
                                .orElse(null);
            }
            var bill =
                    Assembly.count(
                            parts,
                            new RecipeInput() {
                                public int size() {
                                    return 36;
                                }

                                public ItemStack getItem(int i) {
                                    return inventory.getItem(i);
                                }
                            },
                            supplied);
            return new Purchase(
                    new Assembly.Bill(
                            parts,
                            bill.spent(),
                            bill.have(),
                            valid
                                    && getCarried().isEmpty()
                                    && (player.isCreative() || bill.ready())),
                    supply,
                    java.util.Arrays.stream(supplied).boxed().toList());
        }

        @Override
        public boolean clickMenuButton(Player p, int id) {
            if (p != inventory.player || !stillValid(p)) {
                return false;
            }
            preview = null;
            if (id == ME) {
                if (!hasMe()
                        || !ModList.get().isLoaded("ae2wtlib")
                        || !(p instanceof ServerPlayer server)
                        || !getCarried().isEmpty()) {
                    return false;
                }
                var order = estimatePurchase();
                var bill = order.bill();
                if (bill.parts().isEmpty()) {
                    return false;
                }
                var result =
                        order.supply() == null
                                ? WorksSupply.wireless(server, bill)
                                : order.supply().request(bill);
                config.set(8, result.ordinal());
                broadcastChanges();
                return true;
            }
            nextCheck = 0;
            config.set(8, 0);
            if (id >= 0
                    && id < Stock.values().length
                    && Stock.values()[id].available()
                    && (input.isEmpty() || configurable() && Stock.values()[id].cargo())) {
                config.set(0, id);
                config.set(6, 0);
            } else if ((id == SLOPE || id == FLAT) && configurable() && selected().cargo()) {
                config.set(7, id == FLAT ? 1 : 0);
            } else if (id == MIX && configurable()) {
                config.set(0, Stock.GOODS_QUAD.ordinal());
                config.set(6, Sections.initial() + 1);
            } else if (configurable() && layout() != null && id >= CHANGE && id < JOIN + 2) {
                var old = layout();
                var next = id < JOIN ? old.cycle(id - CHANGE) : old.toggle(id - JOIN);
                if (next.equals(old)) {
                    return false;
                }
                config.set(6, next.code() + 1);
            } else if (id >= 16 && id < 16 + 16 * Livery.channels(selected())) {
                config.set(1 + (id - 16) / 16, id % 16);
            } else if (id == RESET) {
                select(selected(), Livery.FACTORY);
            } else if (id >= PRESET && id < PRESET + PALETTES.length) {
                for (int i = 0; i < 5; i++) {
                    config.set(1 + i, PALETTES[id - PRESET][i]);
                }
            } else if (id == BUILD && !p.level().isClientSide) {
                var order = estimatePurchase();
                var bill = order.bill();
                if (!bill.ready()) {
                    return false;
                }
                if (!p.isCreative() && order.supply() != null && !order.supply().consume()) {
                    config.set(8, Status.OFFLINE.ordinal());
                    broadcastChanges();
                    return false;
                }
                var output = result();
                if (!p.isCreative()) {
                    for (int i = 0; i < 36; i++) {
                        if (bill.spent().get(i) > 0) {
                            inventory.removeItem(i, bill.spent().get(i));
                        }
                    }
                }
                input.clearContent();
                setCarried(output);
                access.execute(
                        (level, pos) -> {
                            if (level.getBlockEntity(pos) instanceof Display display) {
                                display.show(output);
                            }
                        });
                inventory.setChanged();
            } else {
                return false;
            }
            broadcastChanges();
            return true;
        }
    }
}
