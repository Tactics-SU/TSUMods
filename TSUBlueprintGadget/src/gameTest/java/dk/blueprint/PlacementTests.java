package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.*;

import java.util.*;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class PlacementTests {
    @GameTest(template = "empty", batch = "transform")
    public static void transformBlueprint(GameTestHelper h) throws Exception {
        var p = BlueprintTests.survival(h, "Mirror");
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("blueprint_gadget:blueprint_gadget")));
        p.setItemInHand(InteractionHand.MAIN_HAND, tool);
        var library = new Library(p, tool, 2);
        var id = GadgetNBT.getUUID(tool);
        var catalog = Catalog.get(p.server, id);
        var row = catalog.create("", "Original", false);
        var cells = new ArrayList<StatePos>();
        var end = new BlockPos(3, 1, 2);
        var stairs = Blocks.OAK_STAIRS.defaultBlockState()
                .setValue(net.minecraft.world.level.block.StairBlock.FACING, net.minecraft.core.Direction.EAST);
        for (var point : BlockPos.betweenClosed(BlockPos.ZERO, end)) {
            var state = point.equals(BlockPos.ZERO) ? stairs : point.equals(end)
                    ? Blocks.GOLD_BLOCK.defaultBlockState() : Blocks.AIR.defaultBlockState();
            cells.add(new StatePos(state, point.immutable()));
        }
        var original = BG2Data.statePosListToNBTMapArray(cells);
        catalog.store(row, original);
        catalog.rows.put(row.getString("id"), row);
        var preview = new CompoundTag();
        preview.put("data", original);
        var selection = new PreviewSelection(message -> {});
        selection.load(preview, p, true);
        selection.setGridPivot(new BlockPos(1, 0, 2));
        selection.omit(selection.visible().getLast());
        selection.transform(BlueprintTransform.RIGHT, p);
        selection.transform(BlueprintTransform.X, p);
        h.assertTrue(selection.pivot().equals(new BlockPos(2, 0, 1)) && selection.visible().size() == 1
                && selection.visible().getFirst().state.is(Blocks.OAK_STAIRS), "pivot or omission moved");
        var req = new CompoundTag();
        selection.writeFilter(req);
        req.putString("id", row.getString("id"));
        req.putString("name", "Mirror");
        h.assertTrue(library.apply(p, req, new CompoundTag(), "variant"), "cannot save variant");
        var saved = catalog.named("", "Mirror");
        h.assertTrue(saved != null && catalog.read(row).equals(original), "lost original");
        var stored = catalog.read(saved).copy();
        var copy = BG2Data.statePosListFromNBTMapArray(stored.copy());
        h.assertTrue(copy.getFirst().pos.equals(new BlockPos(-2, 0, -1))
                && copy.getLast().pos.equals(new BlockPos(0, 1, 2)) && copy.getLast().state.isAir()
                && copy.getFirst().state.getValue(net.minecraft.world.level.block.StairBlock.FACING)
                        == net.minecraft.core.Direction.SOUTH, "variant mismatch");
        var data = BG2Data.get(p.server.overworld());
        data.addToCopyPaste(id, StatePos.rotate90Degrees(copy, null));
        var click = new CompoundTag();
        click.putString("op", "mirrorZ");
        Library.handle(p, click);
        var live = data.getCopyPasteList(id, false);
        h.assertTrue(live.stream().anyMatch(cell -> cell.state.is(Blocks.OAK_STAIRS)
                        && cell.pos.equals(new BlockPos(1, 0, 2))),
                "radial mirror after BG2 rotation");
        h.assertTrue(catalog.read(saved).equals(stored), "radial changed library");
        for (int i = 0; i < 8; i++) {
            var transform = new BlueprintTransform(i);
            var result = transform.apply(cells);
            for (int n = 0; n < cells.size(); n++)
                h.assertTrue(result.get(transform.index(n, end)).pos.equals(transform.pos(cells.get(n).pos)),
                        "wrong dense index " + i + "/" + n);
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "pivot", timeoutTicks = 150)
    public static void pasteOrigin(GameTestHelper h) throws Exception {
        var p = BlueprintTests.survival(h, "Pivot");
        var level = h.getLevel();
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.parse("blueprint_gadget:blueprint_gadget")));
        p.setItemInHand(InteractionHand.MAIN_HAND, tool);
        var library = new Library(p, tool, 2);
        var catalog = Catalog.get(p.server, GadgetNBT.getUUID(tool));
        var row = catalog.create("", "Pivot", false);
        var cells = new ArrayList<StatePos>();
        var end = new BlockPos(2, 1, 2);
        for (var pos : BlockPos.betweenClosed(BlockPos.ZERO, end)) {
            var block = pos.equals(end) ? Blocks.GOLD_BLOCK
                    : pos.equals(BlockPos.ZERO) ? Blocks.STONE : Blocks.AIR;
            cells.add(new StatePos(block.defaultBlockState(), pos.immutable()));
        }
        var original = BG2Data.statePosListToNBTMapArray(cells);
        catalog.store(row, original);
        catalog.rows.put(row.getString("id"), row);
        var request = new CompoundTag();
        request.putString("id", row.getString("id"));
        for (int bad : new int[]{-1, cells.size()}) {
            request.putInt(PasteOrigin.KEY, bad);
            h.assertTrue(!library.apply(p, request, new CompoundTag(), "select"), "invalid pivot");
        }
        var preview = new CompoundTag();
        preview.put("data", original);
        var selection = new PreviewSelection(message -> {});
        selection.load(preview, p, true);
        var air = new BlockPos(1, 1, 1);
        selection.setGridPivot(air);
        selection.writeFilter(request);
        h.assertTrue(library.apply(p, request, new CompoundTag(), "select"), "air pivot rejected");
        h.assertTrue(library.apply(p, request, preview, "preview"), "air preview");
        selection.load(preview, p, true);
        h.assertTrue(selection.pivot().equals(air), "wrong air coordinates");
        var active = BG2Data.get(p.server.overworld()).getCopyPasteList(GadgetNBT.getUUID(tool), false);
        h.assertTrue(active.getFirst().pos.equals(BlockPos.ZERO.subtract(air)), "air offset");
        selection.setPivot(selection.visible().getLast());
        selection.writeFilter(request);
        h.assertTrue(selection.edited() && !selection.filtered(), "pivot changed materials");
        h.assertTrue(library.apply(p, request, new CompoundTag(), "select"), "apply pivot");
        h.assertTrue(library.apply(p, request, preview, "preview"), "preview pivot");
        selection.load(preview, p, true);
        h.assertTrue(selection.pivot().equals(end), "lost active pivot");
        selection.setPivot(null);
        h.assertTrue(!selection.edited() && selection.pivot().equals(BlockPos.ZERO), "reset pivot");
        request.putString("name", "Moved");
        h.assertTrue(library.apply(p, request, new CompoundTag(), "variant"), "save origin");
        var saved = catalog.named("", "Moved");
        h.assertTrue(!saved.getBoolean("skipAir") && catalog.read(row).equals(original), "damaged source");
        var code = new ShareCode("Moved", catalog.read(saved)).encode(level);
        var moved = BG2Data.statePosListFromNBTMapArray(ShareCode.decode(code, level).data());
        h.assertTrue(moved.getLast().pos.equals(BlockPos.ZERO)
                && moved.getFirst().pos.equals(BlockPos.ZERO.subtract(end)), "code lost origin");
        var target = h.absolutePos(new BlockPos(4, 10, 4));
        p.setPos(target.getCenter().add(0, 0, 2));
        p.getInventory().add(new ItemStack(Items.STONE));
        p.getInventory().add(new ItemStack(Items.GOLD_BLOCK));
        tool.getCapability(Capabilities.EnergyStorage.ITEM).receiveEnergy(10000, false);
        GadgetNBT.setAnchorPos(tool, target.below());
        tool.use(level, p, InteractionHand.MAIN_HAND);
        h.runAfterDelay(80, () -> {
            h.assertTrue(level.getBlockState(target).is(Blocks.GOLD_BLOCK), "wrong paste pivot");
            h.assertTrue(level.getBlockState(target.subtract(end)).is(Blocks.STONE), "wrong offset");
            h.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void materials(GameTestHelper h) throws Exception {
        var p = BlueprintTests.survival(h, "Filter");
        var level = h.getLevel();
        var tool =
                new ItemStack(
                        BuiltInRegistries.ITEM.get(
                                ResourceLocation.parse("blueprint_gadget:blueprint_gadget")));
        p.setItemInHand(InteractionHand.MAIN_HAND, tool);
        var bg = BG2Data.get(p.server.overworld());
        var lib = new Library(p, tool, 2);
        var catalog = Catalog.get(p.server, GadgetNBT.getUUID(tool));
        var row = catalog.create("", "Workshop", false);
        var id = row.getString("id");
        var cells = new ArrayList<StatePos>();
        for (var block : List.of(Blocks.TORCH, Blocks.STONE, Blocks.WALL_TORCH, Blocks.PISTON))
            cells.add(new StatePos(block.defaultBlockState(), new BlockPos(cells.size(), 0, 0)));
        var original = BG2Data.statePosListToNBTMapArray(cells);
        catalog.store(row, original);
        catalog.rows.put(id, row);
        var req = new CompoundTag();
        req.putString("id", id);
        req.putIntArray("removed", new int[] {4});
        h.assertTrue(!lib.apply(p, req, new CompoundTag(), "select"), "invalid cell");
        req.putIntArray("removed", new int[] {2});
        h.assertTrue(lib.apply(p, req, new CompoundTag(), "select"), "remove wall torch");
        var partial = bg.getCopyPasteList(GadgetNBT.getUUID(tool), false);
        h.assertTrue(
                partial.get(0).state.is(Blocks.TORCH)
                        && partial.get(2).state.isAir()
                        && partial.get(3).state.is(Blocks.PISTON),
                "incorrect cell removed");
        var preview = new CompoundTag();
        h.assertTrue(
                lib.apply(p, req, preview, "preview")
                        && java.util.Arrays.equals(preview.getIntArray("removed"), new int[] {2}),
                "restore point");
        req.remove("removed");
        req.put(
                "excluded",
                MaterialFilter.encode(
                        Set.of("minecraft:torch", "minecraft:piston", "minecraft:stone")));
        h.assertTrue(!lib.apply(p, req, new CompoundTag(), "select"), "all disabled");
        req.put("excluded", MaterialFilter.encode(Set.of("minecraft:torch", "minecraft:piston")));
        req.putString(MaterialFilter.Removal.KEY, MaterialFilter.Removal.SKIP.name());
        h.assertTrue(lib.apply(p, req, new CompoundTag(), "select"), "temporary selection");
        var selected = bg.getCopyPasteList(GadgetNBT.getUUID(tool), false);
        h.assertTrue(
                selected.size() == 4
                        && selected.get(1).state.is(Blocks.STONE)
                        && selected.stream().filter(it -> it.state.isAir()).count() == 3,
                "torches, piston or origin incorrect");
        var out = new CompoundTag();
        h.assertTrue(
                lib.apply(p, req, out, "preview") && MaterialFilter.read(out).size() == 2,
                "restore checkboxes");
        var restored = new PreviewSelection(message -> {});
        restored.load(out, p, true);
        h.assertTrue(restored.rule == MaterialFilter.Removal.SKIP, "lost removal rule");
        h.assertTrue(catalog.read(row).equals(original), "temporary edit modified original");
        req.putString("name", "Shell");
        h.assertTrue(lib.apply(p, req, new CompoundTag(), "variant"), "filtered copy");
        var shell = catalog.named("", "Shell");
        h.assertTrue(
                shell != null
                        && catalog.read(row).equals(original)
                        && BG2Data.statePosListFromNBTMapArray(catalog.read(shell))
                                .equals(selected),
                "variant damaged original");
        h.assertTrue(!lib.apply(p, req, new CompoundTag(), "variant"), "duplicate variant");
        h.assertTrue(lib.apply(p, req, new CompoundTag(), "overwrite"), "overwrite");
        h.assertTrue(catalog.read(row).equals(catalog.read(shell)), "overwrite mismatch");
        var pos = h.absolutePos(new BlockPos(1, 2, 1));
        p.setPos(pos.getX(), pos.getY() + 2, pos.getZ() + 2);
        var energy = tool.getCapability(Capabilities.EnergyStorage.ITEM);
        int charged = energy.receiveEnergy(10000, false);
        var gadget = (Blueprint.Gadget) tool.getItem();
        p.getInventory().add(new ItemStack(Items.STONE, 2));
        p.getInventory().add(new ItemStack(Items.TORCH, 4));
        p.getInventory().add(new ItemStack(Items.PISTON, 2));
        GadgetNBT.setAnchorPos(tool, pos.below());
        gadget.use(level, p, InteractionHand.MAIN_HAND);
        h.assertTrue(
                energy.getEnergyStored() == charged - gadget.getEnergyCost(),
                "energy for hidden cells");
        h.runAfterDelay(
                30,
                () -> {
                    h.assertTrue(
                            level.getBlockState(pos.east()).is(Blocks.STONE)
                                    && level.getBlockState(pos.east(3)).isAir(),
                            "wrong build");
                    h.assertTrue(
                            p.getInventory().countItem(Items.TORCH) == 4
                                    && p.getInventory().countItem(Items.PISTON) == 2,
                            "disabled resources consumed");
                    var replace = pos.south();
                    level.setBlockAndUpdate(replace, Blocks.GOLD_BLOCK.defaultBlockState());
                    level.setBlockAndUpdate(replace.east(), Blocks.DIRT.defaultBlockState());
                    if (!GadgetNBT.getPasteReplace(tool))
                        GadgetNBT.toggleSetting(
                                tool, GadgetNBT.ToggleableSettings.PASTE_REPLACE.getName());
                    h.assertTrue(GadgetNBT.getPasteReplace(tool), "replace mode disabled");
                    GadgetNBT.setAnchorPos(tool, replace.below());
                    gadget.use(level, p, InteractionHand.MAIN_HAND);
                    h.assertTrue(
                            energy.getEnergyStored() == charged - 2 * gadget.getEnergyCost(),
                            "replace energy="
                                    + energy.getEnergyStored()
                                    + " stone="
                                    + p.getInventory().countItem(Items.STONE)
                                    + " anchor="
                                    + GadgetNBT.getAnchorPos(tool)
                                    + " alive="
                                    + p.isAlive());
                    h.runAfterDelay(
                            65,
                            () -> {
                                h.assertTrue(
                                        level.getBlockState(replace).is(Blocks.GOLD_BLOCK),
                                        "excluded cell excavated");
                                h.assertTrue(
                                        level.getBlockState(replace.east()).is(Blocks.STONE),
                                        "replace not exercised "
                                                + level.getBlockState(replace.east())
                                                + " stone="
                                                + p.getInventory().countItem(Items.STONE));
                                h.succeed();
                            });
                });
    }
}
