package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.setup.Registration;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.context.ItemActionContext;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.CeilingHangingSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class TrapdoorTests {
    @GameTest(template = "empty", batch = "mirroredDecor", timeoutTicks = 180)
    public static void mirrorDetails(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var player = BlueprintTests.survival(h, "MirrorDetails");
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
        player.setItemInHand(InteractionHand.MAIN_HAND, tool);
        var library = new Library(player, tool, 2);
        var catalog = Catalog.get(player.server, GadgetNBT.getUUID(tool));
        var row = catalog.create("", "Details", false);
        var cells = new ArrayList<StatePos>();
        var signs = List.of(Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION, 5),
                Blocks.OAK_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING, Direction.EAST),
                Blocks.OAK_HANGING_SIGN.defaultBlockState().setValue(CeilingHangingSignBlock.ROTATION, 4));
        var lines = List.of("Лицевая", "", "", "", "", "", "Back", "");
        for (var point : BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(4, 5, 0))) {
            int x = point.getX(), y = point.getY();
            if (y < 4 && x < 4) {
                var door = Blocks.SPRUCE_TRAPDOOR.defaultBlockState()
                        .setValue(TrapDoorBlock.FACING, Direction.from2DDataValue(x))
                        .setValue(TrapDoorBlock.HALF, y < 2 ? Half.BOTTOM : Half.TOP)
                        .setValue(TrapDoorBlock.OPEN, y % 2 == 1);
                cells.add(new StatePos(door, point.immutable()));
            } else if (y == 5 && x % 2 == 0) {
                cells.add(new DecorCell(new StatePos(signs.get(x / 2), point.immutable()),
                        DecorCell.EMPTY, DecorCell.EMPTY, lines));
            } else cells.add(new StatePos(Blocks.AIR.defaultBlockState(), point.immutable()));
        }
        catalog.store(row, BG2Data.statePosListToNBTMapArray(cells));
        catalog.rows.put(row.getString("id"), row);
        var req = new CompoundTag();
        req.putString("id", row.getString("id"));
        req.putString("name", "Reflected");
        req.putInt(BlueprintTransform.KEY, BlueprintTransform.X.then(BlueprintTransform.RIGHT).code());
        h.assertTrue(library.apply(player, req, new CompoundTag(), "variant"), "save details");
        var base = h.absolutePos(new BlockPos(2, 8, 6));
        var top = base.above(5);
        for (var support : List.of(top.below(), top.north(), top.north(4).above()))
            level.setBlockAndUpdate(support, Blocks.STONE.defaultBlockState());
        player.getInventory().add(new ItemStack(Blocks.SPRUCE_TRAPDOOR, 16));
        player.getInventory().add(new ItemStack(net.minecraft.world.item.Items.OAK_SIGN, 2));
        player.getInventory().add(new ItemStack(net.minecraft.world.item.Items.OAK_HANGING_SIGN));
        player.setPos(base.getCenter().add(2, 0, 0));
        tool.getCapability(Capabilities.EnergyStorage.ITEM).receiveEnergy(100000, false);
        GadgetNBT.setAnchorPos(tool, base.below());
        tool.use(level, player, InteractionHand.MAIN_HAND);
        h.runAfterDelay(125, () -> {
            for (int i = 0; i < 16; i++) {
                var state = level.getBlockState(base.north(i % 4).above(i / 4));
                var face = Direction.from2DDataValue(i % 4);
                var expected = (face.getAxis() == Direction.Axis.X ? face.getOpposite() : face).getClockWise();
                h.assertTrue(state.is(Blocks.SPRUCE_TRAPDOOR) && state.getValue(TrapDoorBlock.FACING) == expected
                        && state.getValue(TrapDoorBlock.OPEN) == ((i & 4) != 0)
                        && state.getValue(TrapDoorBlock.HALF) == (i < 8 ? Half.BOTTOM : Half.TOP), "door " + i);
            }
            for (var pos : List.of(top, top.north(2), top.north(4))) {
                h.assertTrue(level.getBlockEntity(pos) instanceof SignBlockEntity sign
                        && sign.getFrontText().getMessage(0, false).getString().equals("Лицевая")
                        && sign.getBackText().getMessage(2, false).getString().equals("Back"),
                        "sign text " + pos.subtract(base) + " " + level.getBlockState(pos));
            }
            h.assertTrue(level.getBlockState(top).getValue(StandingSignBlock.ROTATION) == 15
                    && level.getBlockState(top.north(2)).getValue(WallSignBlock.FACING) == Direction.NORTH
                    && level.getBlockState(top.north(4)).getValue(CeilingHangingSignBlock.ROTATION) == 0,
                    "sign orientation");
            System.out.println("Mirrored trapdoors and signs PASSED");
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "trapdoors", timeoutTicks = 200)
    public static void tower(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var p = BlueprintTests.survival(h, "Tower");
        var origin = h.absolutePos(new BlockPos(1, 8, 1));
        var target = origin.south(6);
        var end = origin.offset(3, 3, 0);
        var expected = new ArrayList<BlockState>();
        for (int i = 0; i < 16; i++) {
            var block = Blocks.SPRUCE_TRAPDOOR.defaultBlockState()
                    .setValue(TrapDoorBlock.OPEN, (i & 4) != 0)
                    .setValue(TrapDoorBlock.HALF, i < 8 ? Half.BOTTOM : Half.TOP)
                    .setValue(TrapDoorBlock.FACING, Direction.from2DDataValue(i % 4));
            expected.add(block);
            level.setBlockAndUpdate(origin.offset(i % 4, i / 4, 0), block);
        }
        p.setPos(origin.getCenter().add(0, 0, -2));
        var hand = InteractionHand.MAIN_HAND;
        var copy = new ItemStack(Registration.CopyPaste_Gadget.get());
        p.setItemInHand(hand, copy);
        GadgetNBT.setCopyStartPos(copy, origin);
        GadgetNBT.setCopyEndPos(copy, end);
        var hit = new BlockHitResult(end.getCenter(), Direction.UP, end, false);
        Registration.CopyPaste_Gadget.get().buildAndStore(
                new ItemActionContext(end, hit, p, level, hand, copy), copy);
        var data = BG2Data.get(p.server.overworld());
        verify(h, data.getCopyPasteList(GadgetNBT.getUUID(copy), false), expected, "BG2 copy");
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
        p.setItemInHand(hand, tool);
        p.getInventory().setItem(12, copy);
        var lib = new Library(p, tool, 2);
        lib.inventoryTemplates(p);
        var request = new CompoundTag();
        request.putString("id", "12");
        request.putString("name", "Tower");
        h.assertTrue(lib.apply(p, request, new CompoundTag(), "loadAs"), "tower import");
        var cat = Catalog.get(p.server, GadgetNBT.getUUID(tool));
        var tag = cat.read(cat.named("", "Tower"));
        verify(h, BG2Data.statePosListFromNBTMapArray(tag), expected, "library");
        var code = new ShareCode("Tower", tag).encode(level);
        verify(h, BG2Data.statePosListFromNBTMapArray(ShareCode.decode(code, level).data()),
                expected, "code");
        tool.getCapability(Capabilities.EnergyStorage.ITEM).receiveEnergy(100000, false);
        p.getInventory().add(new ItemStack(Blocks.SPRUCE_TRAPDOOR, 16));
        p.setPos(target.getCenter().add(0, 0, -2));
        GadgetNBT.setAnchorPos(tool, target.below());
        tool.use(level, p, hand);
        h.runAfterDelay(100, () -> {
            for (int i = 0; i < 16; i++) {
                var state = level.getBlockState(target.offset(i % 4, i / 4, 0));
                h.assertTrue(state == expected.get(i), "trapdoor placement " + i + " got " + state);
            }
            System.out.println("Tower: 16 trapdoor states OK (copy, library, code, survival)");
            h.succeed();
        });
    }

    private static void verify(GameTestHelper h, List<StatePos> cells, List<BlockState> expected,
            String stage) {
        h.assertTrue(cells.size() == expected.size(), stage + " wrong size");
        for (var cell : cells) {
            int i = cell.pos.getX() + 4 * cell.pos.getY();
            h.assertTrue(cell.state == expected.get(i), stage + " trapdoor " + i + " got " + cell.state);
        }
    }
}
