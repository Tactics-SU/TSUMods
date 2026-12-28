package dk.blueprint;

import com.copycatsplus.copycats.foundation.copycat.ICopycatBlockEntity;
import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.setup.Registration;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.GadgetUtils;
import com.direwolf20.buildinggadgets2.util.context.ItemActionContext;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import xfacthd.framedblocks.api.block.blockentity.FramedBlockEntity;
import xfacthd.framedblocks.api.block.blockentity.IFramedDoubleBlockEntity;
import xfacthd.framedblocks.api.camo.CamoContainer;
import xfacthd.framedblocks.api.camo.block.AbstractBlockCamoContainer;
import xfacthd.framedblocks.api.camo.block.SimpleBlockCamoContainer;
import xfacthd.framedblocks.common.FBContent;
import xfacthd.framedblocks.common.data.PropertyHolder;
import xfacthd.framedblocks.common.data.property.CornerType;
import xfacthd.framedblocks.common.data.property.SlopeType;

import java.util.*;

/**
 * Диагностика отделки и свойств блоков. Проверяем стабильные условия по этапам,
 * различия материалов выводим отдельно, чтобы не закреплять известные потери как норму.
 */
@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class DecorTests {
    @GameTest(template = "empty", batch = "doubleFrames")
    public static void doubleFrameMaterials(GameTestHelper h) {
        int checked = 0, swapped = 0;
        var failures = new java.util.ArrayList<String>();
        for (var block : BuiltInRegistries.BLOCK) {
            if (!(block instanceof xfacthd.framedblocks.common.block.IFramedDoubleBlock pair)) continue;
            var state = block.defaultBlockState();
            var parts = pair.getBlockPair(state);
            var cells = new java.util.ArrayList<StatePos>();
            var original = new DecorCell(new StatePos(state, BlockPos.ZERO),
                    Blocks.STONE.defaultBlockState(), Blocks.OAK_PLANKS.defaultBlockState(), List.of());
            cells.add(original);
            for (var operation : List.of(BlueprintTransform.X, BlueprintTransform.Z, BlueprintTransform.RIGHT)) {
                var result = (DecorCell) operation.apply(cells).getFirst();
                if (block instanceof xfacthd.framedblocks.common.block.slab.FramedAdjustableDoublePanelBlock) {
                    var prop = xfacthd.framedblocks.api.block.FramedProperties.FACING_HOR;
                    var facing = state.getValue(prop);
                    var expected = operation == BlueprintTransform.RIGHT ? facing.getClockWise()
                            : (operation == BlueprintTransform.X ? net.minecraft.world.level.block.Mirror.FRONT_BACK
                                    : net.minecraft.world.level.block.Mirror.LEFT_RIGHT).mirror(facing);
                    if (result.state.getValue(prop) != expected || result.first != original.first
                            || result.second != original.second)
                        failures.add(state + " " + operation + " expected=" + expected + " actual=" + result.state
                                + " first=" + result.first + " part=" + parts.getA());
                    checked++;
                    continue;
                }
                if (!(result.state.getBlock() instanceof xfacthd.framedblocks.common.block.IFramedDoubleBlock dest)) continue;
                var ordered = dest.getBlockPair(result.state);
                var part = operation == BlueprintTransform.RIGHT ? parts.getA().rotate(Rotation.CLOCKWISE_90)
                        : parts.getA().mirror(operation == BlueprintTransform.X
                                ? net.minecraft.world.level.block.Mirror.FRONT_BACK : net.minecraft.world.level.block.Mirror.LEFT_RIGHT);
                if (ordered.getA() == ordered.getB() || (part != ordered.getA() && part != ordered.getB())) continue;
                boolean swap = part == ordered.getB();
                if (result.first != (swap ? original.second : original.first)
                        || result.second != (swap ? original.first : original.second))
                    failures.add("camo order " + block + " " + operation + " expected swap=" + swap);
                if (swap) swapped++;
                checked++;
            }
        }
        h.assertTrue(checked > 0, "no double frame samples");
        System.out.println("Double frames checked=" + checked + " swapped=" + swapped);
        failures.forEach(s -> System.out.println("Frame mismatch " + s));
        h.assertTrue(failures.isEmpty(), "double frames mismatched=" + failures.size());
        h.succeed();
    }

    private static String material(CamoContainer<?, ?> camo) {
        return camo instanceof AbstractBlockCamoContainer<?> block
                ? BuiltInRegistries.BLOCK.getKey(block.getState().getBlock()).toString() : "empty";
    }

    private static String finish(ServerLevel level, BlockPos pos) {
        var be = level.getBlockEntity(pos);
        if (be instanceof FramedBlockEntity frame) {
            var second = be instanceof IFramedDoubleBlockEntity pair
                    ? "/" + material(pair.getCamoTwo()) : "";
            return material(frame.getCamo()) + second;
        }
        if (be instanceof ICopycatBlockEntity copy)
            return BuiltInRegistries.BLOCK.getKey(copy.getMaterial().getBlock()).toString();
        return "no entity";
    }

    @GameTest(template = "empty", batch = "decor", timeoutTicks = 550)
    public static void frames(GameTestHelper h) throws Exception {
        frames(h, false);
    }

    @GameTest(template = "empty", batch = "upperDecor", timeoutTicks = 550)
    public static void upperFrames(GameTestHelper h) throws Exception {
        frames(h, true);
    }

    private static void frames(GameTestHelper h, boolean upper) throws Exception {
        var names = List.of("framedblocks:framed_cube", "framedblocks:framed_slope",
                "framedblocks:framed_corner_slope", "framedblocks:framed_inner_corner_slope",
                "framedblocks:framed_double_corner", "framedblocks:framed_double_slope",
                "copycats:copycat_block", "copycats:copycat_slope", "copycats:copycat_corner_slice");
        var level = h.getLevel();
        var p = BlueprintTests.survival(h, "Decorator");
        var origin = h.absolutePos(new BlockPos(1, upper ? 32 : 8, 1));
        var target = origin.above(7);
        var end = origin.offset(4, 0, 4);
        var positions = new LinkedHashMap<BlockPos, String>();
        for (int i = 0; i < names.size(); i++) {
            var delta = new BlockPos((i % 3) * 2, 0, (i / 3) * 2);
            positions.put(delta, names.get(i));
            var pos = origin.offset(delta);
            var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(names.get(i)));
            h.assertTrue(block != Blocks.AIR, names.get(i));
            level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(target.offset(delta).below(), Blocks.STONE.defaultBlockState());
            var shape = block.defaultBlockState().rotate(Rotation.CLOCKWISE_90);
            if (upper && shape.hasProperty(BlockStateProperties.HALF))
                shape = shape.setValue(BlockStateProperties.HALF, Half.TOP);
            if (upper && shape.hasProperty(PropertyHolder.CORNER_TYPE))
                shape = shape.setValue(PropertyHolder.CORNER_TYPE, CornerType.TOP);
            if (upper && shape.hasProperty(PropertyHolder.SLOPE_TYPE))
                shape = shape.setValue(PropertyHolder.SLOPE_TYPE, SlopeType.TOP);
            level.setBlockAndUpdate(pos, shape);
            var be = level.getBlockEntity(pos);
            if (be instanceof FramedBlockEntity frame) {
                frame.setCamo(new SimpleBlockCamoContainer(Blocks.STONE_BRICKS.defaultBlockState(),
                        FBContent.FACTORY_BLOCK.get()), false);
                if (frame instanceof IFramedDoubleBlockEntity)
                    frame.setCamo(new SimpleBlockCamoContainer(Blocks.OAK_PLANKS.defaultBlockState(),
                            FBContent.FACTORY_BLOCK.get()), true);
            } else if (be instanceof ICopycatBlockEntity copy) {
                copy.setMaterial(Blocks.STONE_BRICKS.defaultBlockState());
                copy.setConsumedItem(new ItemStack(Blocks.STONE_BRICKS));
            }
            var expected = be instanceof IFramedDoubleBlockEntity
                    ? "minecraft:stone_bricks/minecraft:oak_planks" : "minecraft:stone_bricks";
            h.assertTrue(expected.equals(finish(level, pos)), "source finish " + names.get(i));
            System.out.println("Source " + names.get(i) + " " + level.getBlockState(pos)
                    + " material=" + finish(level, pos));
        }

        var result = capture(h, p, origin, end, upper);
        var captured = result.captured();
        var stored = result.stored();
        var tool = result.tool();
        var hand = InteractionHand.MAIN_HAND;
        for (var delta : positions.keySet()) {
            var item = level.getBlockState(origin.offset(delta)).getBlock().asItem();
            var state = level.getBlockState(origin.offset(delta));
            var required = GadgetUtils.getDropsForBlockState(
                    level, target.offset(delta), state, p);
            System.out.println("Required " + item + " -> " + required);
            p.getInventory().add(new ItemStack(item, 4));
        }
        p.getInventory().add(new ItemStack(Blocks.STONE_BRICKS, 32));
        p.getInventory().add(new ItemStack(Blocks.OAK_PLANKS, 32));
        p.setPos(target.getCenter().add(0, 0, -2));
        GadgetNBT.setAnchorPos(tool, target.below());
        tool.use(level, p, hand);
        h.runAfterDelay(150, () -> {
            positions.forEach((delta, name) -> {
                var state = level.getBlockState(origin.offset(delta));
                var dest = level.getBlockState(target.offset(delta));
                h.assertTrue(at(captured, delta) == state && at(stored, delta) == state, "shape " + name);
                h.assertTrue(dest == state, "survival shape " + name);
                h.assertTrue(finish(level, origin.offset(delta)).equals(finish(level, target.offset(delta))),
                        "missing survival finish " + name);
                h.assertTrue(p.getInventory().countItem(state.getBlock().asItem()) == 3,
                        "wrong frame payment " + name);
                System.out.println("Decor " + name + " BG2=" + (at(captured, delta) == state)
                        + " library=" + (at(stored, delta) == state) + " pasted=" + dest
                        + " finish=" + finish(level, target.offset(delta)));
            });
            System.out.println("Decor remaining bricks=" + p.getInventory().countItem(Blocks.STONE_BRICKS.asItem())
                    + ", oak=" + p.getInventory().countItem(Blocks.OAK_PLANKS.asItem()));
            h.assertTrue(p.getInventory().countItem(Blocks.STONE_BRICKS.asItem()) == 23
                    && p.getInventory().countItem(Blocks.OAK_PLANKS.asItem()) == 30, "finish cost");
            var creative = target.above(7);
            positions.forEach((delta, name) -> {
                var item = level.getBlockState(origin.offset(delta)).getBlock().asItem();
                System.out.println("Balance " + name + " " + p.getInventory().countItem(item));
                level.setBlockAndUpdate(creative.offset(delta).below(), Blocks.STONE.defaultBlockState());
            });
            p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            h.assertTrue(p.isCreative(), "creative control");
            p.setPos(creative.getCenter().add(0, 0, -2));
            GadgetNBT.setAnchorPos(tool, creative.below());
            tool.use(level, p, hand);
        });
        h.runAfterDelay(300, () -> {
            positions.forEach((delta, name) -> {
                var pos = target.above(7).offset(delta);
                h.assertTrue(level.getBlockState(pos) == level.getBlockState(origin.offset(delta)),
                        "creative frame shape " + name);
                h.assertTrue(finish(level, origin.offset(delta)).equals(finish(level, pos)),
                        "missing creative finish " + name);
                System.out.println("Creative " + name + " " + level.getBlockState(pos)
                        + " finish=" + finish(level, pos));
            });
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            p.getInventory().clearOrCountMatchingItems(s -> s.is(Blocks.OAK_PLANKS.asItem()),
                    -1, p.inventoryMenu.getCraftSlots());
            var partial = target.above(14);
            for (var delta : positions.keySet())
                level.setBlockAndUpdate(partial.offset(delta).below(), Blocks.STONE.defaultBlockState());
            p.setPos(partial.getCenter().add(0, 0, -2));
            GadgetNBT.setAnchorPos(tool, partial.below());
            tool.use(level, p, hand);
        });
        h.runAfterDelay(385, () -> {
            positions.forEach((delta, name) -> {
                var pos = target.above(14).offset(delta);
                boolean missing = name.contains("double");
                h.assertTrue(level.isEmptyBlock(pos) == missing, "missing oak " + name);
                var item = level.getBlockState(origin.offset(delta)).getBlock().asItem();
                h.assertTrue(p.getInventory().countItem(item) == (missing ? 3 : 2),
                        "partial frame payment " + name);
            });
            h.assertTrue(p.getInventory().countItem(Blocks.STONE_BRICKS.asItem()) == 16,
                    "charged for skipped finishes");
            var transform = BlueprintTransform.X.then(BlueprintTransform.RIGHT);
            var mirrored = transform.apply(BG2Data.statePosListToNBTMapArray(new java.util.ArrayList<>(stored)));
            var data = BG2Data.get(p.server.overworld());
            data.addToCopyPaste(GadgetNBT.getUUID(tool), BG2Data.statePosListFromNBTMapArray(mirrored));
            GadgetNBT.setCopyUUID(tool);
            p.getInventory().add(new ItemStack(Blocks.OAK_PLANKS, 2));
            var base = target.above(21).offset(4, 0, 4);
            for (var delta : positions.keySet())
                level.setBlockAndUpdate(base.offset(transform.pos(delta)).below(), Blocks.STONE.defaultBlockState());
            p.setPos(base.getCenter().add(0, 0, -2));
            GadgetNBT.setAnchorPos(tool, base.below());
            tool.use(level, p, hand);
        });
        h.runAfterDelay(510, () -> {
            positions.forEach((delta, name) -> {
                var src = origin.offset(delta);
                var dst = target.above(21).offset(4 - delta.getZ(), 0, 4 - delta.getX());
                var shape = level.getBlockState(src).mirror(net.minecraft.world.level.block.Mirror.FRONT_BACK)
                        .rotate(Rotation.CLOCKWISE_90);
                h.assertTrue(level.getBlockState(dst) == shape, "transformed shape " + name);
                h.assertTrue(finish(level, src).equals(finish(level, dst)), "transformed materials " + name);
            });
            h.assertTrue(p.getInventory().countItem(Blocks.OAK_PLANKS.asItem()) == 0
                    && p.getInventory().countItem(Blocks.STONE_BRICKS.asItem()) == 7, "mirror material cost");
            System.out.println("Mirrored decor PASSED upper=" + upper);
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "house", timeoutTicks = 400)
    public static void house(GameTestHelper h) throws Exception {
        house(h, false);
    }

    @GameTest(template = "empty", batch = "basicHouse", timeoutTicks = 400)
    public static void basicHouse(GameTestHelper h) throws Exception {
        house(h, true);
    }

    private static void house(GameTestHelper h, boolean direct) throws Exception {
        var level = h.getLevel();
        var p = BlueprintTests.survival(h, "BuilderQA");
        var origin = h.absolutePos(new BlockPos(1, direct ? 60 : 16, 1));
        var target = origin.above(8);
        var states = List.of(
                Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.OPEN, true)
                        .setValue(DoorBlock.HINGE, DoorHingeSide.RIGHT)
                        .setValue(DoorBlock.FACING, Direction.WEST),
                Blocks.SPRUCE_FENCE_GATE.defaultBlockState().setValue(FenceGateBlock.OPEN, true)
                        .setValue(FenceGateBlock.FACING, Direction.EAST),
                Blocks.SPRUCE_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.OPEN, true)
                        .setValue(TrapDoorBlock.HALF, Half.TOP),
                Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.HALF, Half.TOP)
                        .setValue(StairBlock.FACING, Direction.WEST),
                Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP),
                Blocks.SPRUCE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP)
                        .setValue(SlabBlock.WATERLOGGED, true),
                Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X),
                Blocks.CANDLE.defaultBlockState().setValue(CandleBlock.LIT, true)
                        .setValue(CandleBlock.CANDLES, 3),
                Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false),
                Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR)
                        .setValue(LeverBlock.POWERED, true),
                Blocks.REPEATER.defaultBlockState().setValue(RepeaterBlock.DELAY, 4)
                        .setValue(RepeaterBlock.FACING, Direction.WEST),
                Blocks.COMPARATOR.defaultBlockState().setValue(ComparatorBlock.MODE, ComparatorMode.SUBTRACT),
                Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION, 5),
                Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.EAST),
                Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7),
                Blocks.SUNFLOWER.defaultBlockState());
        var samples = new LinkedHashMap<BlockPos, BlockState>();
        for (int i = 0; i < states.size(); i++) {
            var state = states.get(i);
            var delta = new BlockPos(i % 4 * 3, 0, i / 4 * 3);
            var support = state.is(Blocks.WHEAT) ? Blocks.FARMLAND.defaultBlockState()
                    .setValue(FarmBlock.MOISTURE, 7) : state.is(Blocks.SUNFLOWER)
                    ? Blocks.DIRT.defaultBlockState() : Blocks.STONE.defaultBlockState();
            for (var base : List.of(origin, target))
                level.setBlockAndUpdate(base.offset(delta).below(), support);
            samples.put(delta, state);
            if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF))
                samples.put(delta.above(), state.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF,
                        DoubleBlockHalf.UPPER));
        }
        samples.forEach((delta, state) -> level.setBlock(origin.offset(delta), state, 2));
        var sign = (SignBlockEntity) level.getBlockEntity(origin.south(9));
        sign.setText(sign.getFrontText().setMessage(0, Component.literal("Tower")), true);
        sign.setText(sign.getBackText().setMessage(2, Component.literal("Башня")), false);
        var barrel = (Container) level.getBlockEntity(origin.offset(3, 0, 9));
        barrel.setItem(0, new ItemStack(Items.APPLE));
        samples.forEach((delta, state) -> h.assertTrue(level.getBlockState(origin.offset(delta)) == state,
                "invalid source " + delta + " " + level.getBlockState(origin.offset(delta))));
        h.assertTrue(sign.getFrontText().getMessage(0, false).getString().equals("Tower"),
                "source sign missing");
        h.assertTrue(!barrel.isEmpty(), "empty source barrel");
        var model = capture(h, p, origin, origin.offset(9, 1, 9), direct);
        for (var state : states) {
            var item = state.is(Blocks.WHEAT) ? Items.WHEAT_SEEDS : state.getBlock().asItem();
            p.getInventory().add(new ItemStack(item, 5));
        }
        p.getInventory().add(new ItemStack(Items.WATER_BUCKET));
        p.setPos(target.getCenter().add(0, 0, -2));
        GadgetNBT.setAnchorPos(model.tool(), target.below());
        model.tool().use(level, p, InteractionHand.MAIN_HAND);
        h.runAfterDelay(150, () -> {
            samples.forEach((delta, state) -> {
                var captured = at(model.captured(), delta);
                var placed = level.getBlockState(target.offset(delta));
                if (state.is(Blocks.CANDLE) || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SPRUCE_FENCE_GATE)
                        || state.getBlock() instanceof TrapDoorBlock || state.is(Blocks.STONE_BRICK_STAIRS)
                        || state.is(Blocks.OAK_SLAB) || state.is(Blocks.OAK_LOG)
                        || state.is(Blocks.LEVER) || state.is(Blocks.REPEATER)
                        || state.is(Blocks.COMPARATOR) || state.is(Blocks.OAK_SIGN)
                        || state.is(Blocks.BARREL))
                    h.assertTrue(captured == state && placed == state, "state regression " + state);
                System.out.println("House " + state + " copy=" + (captured == state ? "OK" : captured)
                        + " placed=" + (placed == state ? "OK" : placed));
            });
            h.assertTrue(level.getBlockEntity(target.south(9)) instanceof SignBlockEntity copy
                    && copy.getFrontText().getMessage(0, false).getString().equals("Tower")
                    && copy.getBackText().getMessage(2, false).getString().equals("Башня")
                    && copy.getFrontText().getMessage(0, false).getStyle().getClickEvent() == null,
                    "sign text or unsafe style");
            h.assertTrue(level.getBlockEntity(target.offset(3, 0, 9)) instanceof Container box
                    && box.isEmpty(), "survival placement duplicated barrel items");
            System.out.println("House candle cost=" + (5 - p.getInventory().countItem(Items.CANDLE)));
            h.succeed();
        });
    }

    private record Model(ItemStack tool, List<StatePos> captured, List<StatePos> stored) {}

    private static Model capture(GameTestHelper h, ServerPlayer p,
            BlockPos origin, BlockPos end, boolean direct) throws Exception {
        var level = h.getLevel();
        var hand = InteractionHand.MAIN_HAND;
        p.setPos(origin.getCenter().add(0, 0, -2));
        var copy = new ItemStack(Registration.CopyPaste_Gadget.get());
        p.setItemInHand(hand, copy);
        GadgetNBT.setCopyStartPos(copy, origin);
        GadgetNBT.setCopyEndPos(copy, end);
        var hit = new BlockHitResult(end.getCenter(), Direction.UP, end, false);
        Registration.CopyPaste_Gadget.get().buildAndStore(
                new ItemActionContext(end, hit, p, level, hand, copy), copy);
        var data = BG2Data.get(p.server.overworld());
        var captured = data.getCopyPasteList(GadgetNBT.getUUID(copy), false);
        if (direct) {
            GadgetNBT.setMode(copy, new com.direwolf20.buildinggadgets2.util.modes.Paste());
            copy.getCapability(Capabilities.EnergyStorage.ITEM).receiveEnergy(100000, false);
            System.out.println("Basic Copy-Paste Gadget without library: " + captured.size());
            return new Model(copy, captured, captured);
        }
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("blueprint_gadget:blueprint_gadget")));
        p.setItemInHand(hand, tool);
        p.getInventory().setItem(12, copy);
        var library = new Library(p, tool, 2);
        library.inventoryTemplates(p);
        var request = new CompoundTag();
        request.putString("id", "12");
        request.putString("name", "Facade");
        h.assertTrue(library.apply(p, request, new CompoundTag(), "loadAs"), "decor import");
        var catalog = Catalog.get(p.server, GadgetNBT.getUUID(tool));
        var tag = catalog.read(catalog.named("", "Facade"));
        System.out.println("Model fields " + tag.getAllKeys());
        var stored = BG2Data.statePosListFromNBTMapArray(tag);
        h.assertTrue(stored.size() == captured.size(), "wrong library size");
        for (var cell : captured)
            h.assertTrue(at(stored, cell.pos) == cell.state, "library changed state " + cell.pos);
        if (stored.stream().anyMatch(cell -> DecorCell.framed(cell.state))) {
            var moved = PasteOrigin.move(tag, stored.size() - 1);
            var code = new ShareCode("Facade", moved).encode(level);
            var exchanged = BG2Data.statePosListFromNBTMapArray(ShareCode.decode(code, level).data());
            var rotated = StatePos.rotate90Degrees(exchanged, null);
            h.assertTrue(rotated.stream().filter(cell -> cell instanceof DecorCell).count() == 9,
                    "code or rotation lost finish");
        }
        var response = new CompoundTag();
        response.put("data", tag);
        var selection = new PreviewSelection(message -> {});
        selection.load(response, p, false);
        System.out.println("Bill " + selection.materials().stream()
                .map(item -> item.id() + "=" + selection.need(item)).toList());
        if (end.getY() == origin.getY()) {
            var brick = selection.materials().stream().filter(m -> m.id().equals("minecraft:stone_bricks"))
                    .findFirst().orElseThrow();
            var oak = selection.materials().stream().filter(m -> m.id().equals("minecraft:oak_planks"))
                    .findFirst().orElseThrow();
            h.assertTrue(selection.need(brick) == 9 && selection.need(oak) == 2, "decor bill");
            selection.omit(selection.visible().stream().filter(cell -> cell instanceof DecorCell d
                    && !d.second.isAir()).findFirst().orElseThrow());
            h.assertTrue(selection.need(brick) == 8 && selection.need(oak) == 1, "filtered bill");
        } else {
            var candles = selection.materials().stream().filter(m -> m.id().equals("minecraft:candle"))
                    .findFirst().orElseThrow();
            h.assertTrue(selection.need(candles) == 3, "candle bill");
        }
        tool.getCapability(Capabilities.EnergyStorage.ITEM).receiveEnergy(100000, false);
        return new Model(tool, captured, stored);
    }

    private static BlockState at(List<StatePos> cells, BlockPos delta) {
        return cells.stream().filter(s -> s.pos.equals(delta)).findFirst().orElseThrow().state;
    }
}
