package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import net.neoforged.neoforge.capabilities.Capabilities;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.modes.Copy;
import com.direwolf20.buildinggadgets2.util.modes.Paste;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import java.util.ArrayList;
import java.util.BitSet;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class AreaTests {
    // 64 x 12 x 5 railway slope, with the optional Railways track replaced by stone.
    @GameTest(template = "empty", batch = "fillRotation")
    public static void rotatedFillStorage(GameTestHelper h) throws Exception {
        var model = ShareCode.decode("BP1:eJztlkFKw0AUhl9q4k6KgnsP4NaN0K0g9AYiJWmmJZB2JBkUdx5C3HsNRak3mCP0FNJVI2knTdJMksaaTMA3b_FgSOb_efPnI9Dlr_yNv_NP_nHGX_hz8BV8Q7g00OEQjifOlAw9c8QubYd6DiNwGm8NqWW5xGd0SuAo3jYdDy4yLw5817Ru2OMd6VmUMTo5fzAZ8Vw6HhO7NzJdn9zCSfzaPXXsQXhUN95bS6WX1nh1UnWwqia9dHJK3zhRo5-eSX0TKdfP-gAl-tG9RClJ-vm9r6r65TOqdlt_q189v3qq6nBSPJG0fp1e5PnN16_Hx3Z-y_XrvR3kf1leVOlnc6tGv138j1OC_N_tvor1kf_NUxf5H5chmQzyX55bNfpZH8j_qIy987uf_i73VayP_P_P_DeU8182GeS_PLdq9LM-kP_JSn6XyP98H8j_9vFf_f-_bDLIf3lu1ehnfSD_i50h_2U-kP8t5P_Vdb8PoPGnYL1gLjosRZ-JDgvRIXx2NcW56LAUfSY6LLY_TDwfGj3_B6B2M6M", h.getLevel()).data();
        var cells = AreaMask.working(model);
        var expected = new java.util.HashSet<BlockPos>();
        for (var c : cells) if (c instanceof FillCell) expected.add(c.pos);
        h.assertTrue(expected.size() == 1540, "slope marker count");
        for (int turn = 1; turn <= 4; turn++) {
            cells = StatePos.rotate90Degrees(cells, null);
            cells = BG2Data.statePosListFromNBTMapArray(BG2Data.statePosListToNBTMapArray(cells));
            var actual = new java.util.HashSet<BlockPos>();
            for (var c : cells) if (c instanceof FillCell) actual.add(c.pos);
            var transform = new BlueprintTransform(turn % 4);
            var target = expected.stream().map(transform::pos).collect(java.util.stream.Collectors.toSet());
            h.assertTrue(actual.equals(target), "BG2 turn " + turn + " kept " + actual.size() + " markers");
        }
        var player = BlueprintTests.survival(h, "FillRotation");
        var preview = new CompoundTag();
        preview.put("data", model);
        var selection = new PreviewSelection(s -> {});
        selection.load(preview, player, false);
        selection.transform(BlueprintTransform.X, player);
        for (int turn = 1; turn <= 4; turn++) {
            selection.transform(BlueprintTransform.RIGHT, player);
            var request = new CompoundTag();
            selection.writeFilter(request);
            var saved = FilterRequest.read(request).apply(player, model);
            var transform = new BlueprintTransform(4 | (turn % 4));
            var target = expected.stream().map(transform::pos).collect(java.util.stream.Collectors.toSet());
            var actual = new java.util.HashSet<BlockPos>();
            for (var c : AreaMask.working(saved)) if (c instanceof FillCell) actual.add(c.pos);
            h.assertTrue(actual.equals(target), "mirrored library turn " + turn);
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "lining", timeoutTicks = 200)
    public static void lining(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var p = BlueprintTests.survival(h, "Lining");
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
        p.setItemInHand(InteractionHand.MAIN_HAND, tool);
        GadgetNBT.setMode(tool, new Paste());
        var cells = new ArrayList<StatePos>();
        for (int i = 0; i < 6; i++) cells.add(new StatePos(Blocks.AIR.defaultBlockState(), new BlockPos(i, 0, 0)));
        var data = BG2Data.statePosListToNBTMapArray(cells);
        var draft = new AreaDraft(AreaMask.of(data), new BitSet(), FillPlan.NONE, 0);
        draft.begin(0, AreaDraft.Tool.OCCUPIED, false);
        draft.drag(4);
        draft.begin(5, AreaDraft.Tool.FILL, false);
        draft.material(Blocks.GLASS);
        draft.lining(Blocks.OAK_PLANKS);
        draft.undo();
        var plan = draft.plan();
        h.assertTrue(plan.occupied().cardinality() == 5 && plan.lining() == Blocks.DIRT, "undo lining");
        plan.write(data);
        var share = new ShareCode("lining", BG2Data.statePosListToNBTMapArray(AreaMask.working(data)));
        var saved = ShareCode.decode(share.encode(level), level).data();
        h.assertTrue(plan.equals(FillPlan.read(saved)), "mixed BP1");
        var restored = AreaMask.working(saved);
        var rotated = StatePos.rotate90Degrees(restored, null);
        h.assertTrue(rotated.stream().filter(c -> c instanceof FillCell f && f.occupied).count() == 5, "rotation");
        var row = Catalog.get(p.server, GadgetNBT.getUUID(tool)).create("", "Lining", false);
        new GadgetStorage(tool, BG2Data.get(p.server.overworld())).activate(row, AreaMask.working(saved));
        var start = h.absolutePos(new BlockPos(2, 8, 2));
        level.setBlockAndUpdate(start, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(start.east(2), Blocks.CAVE_AIR.defaultBlockState());
        level.setBlockAndUpdate(start.east(3), Blocks.CHEST.defaultBlockState());
        level.setBlockAndUpdate(start.east(4), Blocks.DIRT.defaultBlockState());
        level.setBlockAndUpdate(start.east(5), Blocks.STONE.defaultBlockState());
        var energy = tool.getCapability(Capabilities.EnergyStorage.ITEM);
        energy.receiveEnergy(100000, false);
        int before = energy.getEnergyStored();
        p.getInventory().add(new ItemStack(Blocks.DIRT, 6));
        p.getInventory().add(new ItemStack(Blocks.GLASS, 2));
        p.setPos(start.north(2).getCenter());
        if (GadgetNBT.getPasteReplace(tool))
            GadgetNBT.toggleSetting(tool, GadgetNBT.ToggleableSettings.PASTE_REPLACE.getName());
        GadgetNBT.setAnchorPos(tool, start.below());
        tool.use(level, p, InteractionHand.MAIN_HAND);
        h.runAfterDelay(45, () -> {
            h.assertTrue(level.getBlockState(start).is(Blocks.STONE) && level.getBlockState(start.east()).isAir()
                    && energy.getEnergyStored() == before, "ordinary paste");
            GadgetNBT.toggleSetting(tool, GadgetNBT.ToggleableSettings.PASTE_REPLACE.getName());
            GadgetNBT.setAnchorPos(tool, start.below());
            tool.use(level, p, InteractionHand.MAIN_HAND);
        });
        h.runAfterDelay(125, () -> {
            h.assertTrue(level.getBlockState(start).is(Blocks.DIRT), "stone was not replaced " + level.getBlockState(start) + " FE spent " + (before - energy.getEnergyStored()));
            h.assertTrue(level.getBlockState(start.east()).isAir() && level.getBlockState(start.east(2)).isAir(), "air filled");
            h.assertTrue(level.getBlockState(start.east(3)).is(Blocks.CHEST)
                    && level.getBlockState(start.east(4)).is(Blocks.DIRT)
                    && level.getBlockState(start.east(5)).is(Blocks.STONE), "protected cells");
            h.assertTrue(p.getInventory().countItem(Blocks.DIRT.asItem()) == 5, "lining cost");
            h.assertTrue(energy.getEnergyStored() == before - ((Blueprint.Gadget) tool.getItem()).getEnergyCost(), "lining energy");
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "layerFill", timeoutTicks = 150)
    public static void layeredFill(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var p = BlueprintTests.survival(h, "LayerFill");
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
        p.setItemInHand(InteractionHand.MAIN_HAND, tool);
        var id = GadgetNBT.getUUID(tool);
        var catalog = Catalog.get(p.server, id);
        var row = catalog.create("", "Layer test", false);
        var cells = new ArrayList<StatePos>();
        for (var point : BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(3, 2, 0))) {
            var block = point.getX() == 0 ? Blocks.GLASS : Blocks.AIR;
            cells.add(new StatePos(block.defaultBlockState(), point.immutable()));
        }
        var data = BG2Data.statePosListToNBTMapArray(cells);
        catalog.store(row, data);
        catalog.rows.put(row.getString("id"), row);
        var old = data.copy();
        old.putByteArray(AreaMask.LEGACY, new byte[]{2});
        AreaMask.of(old).migrate(old);
        h.assertTrue(AreaMask.read(old).equals(BitSet.valueOf(new long[]{0x222})), "legacy columns");
        var preview = new CompoundTag();
        preview.put("data", data);
        var selection = new PreviewSelection(s -> {});
        selection.load(preview, p, false);
        var hidden = new BitSet();
        hidden.set(4);
        hidden.set(7);
        var fill = new BitSet();
        fill.set(5, 7);
        h.assertTrue(selection.applyArea(hidden, new FillPlan(fill, Blocks.DIRT), p), "area edit");
        h.assertTrue(selection.applyArea(hidden, new FillPlan(fill, Blocks.OAK_PLANKS), p), "change material");
        h.assertTrue(selection.size() == 4 && selection.materials().stream()
                .anyMatch(m -> m.stack().is(Blocks.OAK_PLANKS.asItem()) && selection.need(m) == 2), "estimate");
        var req = new CompoundTag();
        selection.writeFilter(req);
        req.putString("id", row.getString("id"));
        req.putString("name", "Fill version");
        var library = new Library(p, tool, 2);
        h.assertTrue(library.apply(p, req, new CompoundTag(), "variant"), "save");
        var saved = catalog.read(catalog.rows.get(GadgetStorage.selected(tool)));
        h.assertTrue(FillPlan.read(saved).cells().equals(fill), "saved fill");
        preview.put("data", saved);
        selection.load(preview, p, false);
        h.assertTrue(selection.columns(p).size() == 3, "underlying cells lost");
        selection.transform(BlueprintTransform.RIGHT, p);
        h.assertTrue(selection.fill().cells().equals(fill) && selection.size() == 4, "layer rotation");
        h.assertTrue(selection.applyArea(hidden, FillPlan.NONE, p) && selection.size() == 2,
                "brush failed to restore air");
        var clear = new CompoundTag();
        selection.writeFilter(clear);
        var cleared = FilterRequest.read(clear).apply(p, saved);
        h.assertTrue(cleared != null && FillPlan.read(cleared).cells().isEmpty(), "clear saved fill");
        var share = new ShareCode("fill", BG2Data.statePosListToNBTMapArray(AreaMask.working(saved)));
        var imported = ShareCode.decode(share.encode(level), level);
        h.assertTrue(FillPlan.read(imported.data()).equals(FillPlan.read(saved)), "share");
        var world = BG2Data.get(p.server.overworld());
        var restored = BG2Data.statePosListFromNBTMapArray(world.getCopyPasteListAsNBTMap(id, false));
        h.assertTrue(restored.stream().filter(c -> c instanceof FillCell).count() == 2, "lost fill marker");
        var rotated = StatePos.rotate90Degrees(restored, null);
        h.assertTrue(rotated.stream().anyMatch(c -> c instanceof FillCell && c.pos.equals(new BlockPos(0, 1, 2))),
                "rotation lost fill");
        world.addToCopyPaste(id, restored);
        var start = h.absolutePos(new BlockPos(2, 8, 2));
        for (int i = 0; i < 4; i++)
            if (i != 2) level.setBlockAndUpdate(start.above().east(i), Blocks.STONE.defaultBlockState());
        tool.getCapability(Capabilities.EnergyStorage.ITEM).receiveEnergy(100000, false);
        p.getInventory().add(new ItemStack(Blocks.GLASS, 2));
        p.getInventory().add(new ItemStack(Blocks.OAK_PLANKS, 2));
        if (!GadgetNBT.getPasteReplace(tool))
            GadgetNBT.toggleSetting(tool, GadgetNBT.ToggleableSettings.PASTE_REPLACE.getName());
        p.setPos(start.north(2).getCenter());
        GadgetNBT.setAnchorPos(tool, start.below());
        tool.use(level, p, InteractionHand.MAIN_HAND);
        h.runAfterDelay(85, () -> {
            for (int i = 0; i < 4; i++)
                h.assertTrue(level.getBlockState(start.above().east(i)).is(i == 2 ? Blocks.OAK_PLANKS : Blocks.STONE),
                        "middle layer " + i + " " + level.getBlockState(start.above().east(i)));
            h.assertTrue(level.getBlockState(start).is(Blocks.GLASS)
                    && level.getBlockState(start.above(2)).is(Blocks.GLASS), "column was removed");
            h.assertTrue(p.getInventory().countItem(Blocks.OAK_PLANKS.asItem()) == 1, "charged occupied fill");
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "area", timeoutTicks = 150)
    public static void diagonal(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var p = BlueprintTests.survival(h, "Diagonal");
        var hand = InteractionHand.MAIN_HAND;
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
        p.setItemInHand(hand, tool);
        var start = h.absolutePos(new BlockPos(2, 8, 2));
        var end = start.east(4).south(4).above();
        for (var point : BlockPos.betweenClosed(start, end))
            if (point.getY() == start.getY() || point.equals(end))
                level.setBlockAndUpdate(point, Blocks.GLASS.defaultBlockState());
        GadgetNBT.setMode(tool, new Copy());
        var shape = new CompoundTag();
        shape.putString("op", "copyShape");
        shape.putInt("shape", 1);
        Library.handle(p, shape);
        p.setXRot(90);
        for (var corner : java.util.List.of(start, end)) {
            p.setPos(corner.above().getBottomCenter());
            p.setShiftKeyDown(corner.equals(end));
            p.setOldPosAndRot();
            tool.use(level, p, hand);
        }
        p.setShiftKeyDown(false);
        h.assertTrue(GadgetCopy.shape(tool, true) == 1, "G selection lost");
        GadgetNBT.setMode(tool, new Paste());
        var library = new Library(p, tool, 2);
        library.inventoryTemplates(p);
        var req = new CompoundTag();
        req.putString("id", GadgetCopy.SOURCE);
        var preview = new CompoundTag();
        h.assertTrue(library.apply(p, req, preview, "templatePreview"), "local preview");
        var selection = new PreviewSelection(s -> {});
        selection.load(preview, p, false);
        h.assertTrue(selection.size() == 6 && selection.need(selection.materials().getFirst()) == 6,
                "masked estimate " + selection.size());
        req.putString("name", "Diagonal");
        h.assertTrue(library.apply(p, req, new CompoundTag(), "loadAs"), "save diagonal");
        req.putString("id", GadgetStorage.selected(tool));
        h.assertTrue(library.apply(p, req, preview, "preview"), "saved preview");
        selection.load(preview, p, true);
        h.assertTrue(selection.area().cardinality() == 40 && selection.size() == 6, "lost area");
        selection.transform(BlueprintTransform.RIGHT, p);
        h.assertTrue(selection.area().equals(new AreaMask(5, 5, 2).diagonal(true, 1)), "rotation");
        selection.transform(BlueprintTransform.X, p);
        h.assertTrue(selection.area().equals(new AreaMask(5, 5, 2).diagonal(false, 1)), "mirror");
        h.assertTrue(selection.applyArea(new BitSet()) && selection.size() == 26, "restore");
        var world = BG2Data.get(p.server.overworld());
        var id = GadgetNBT.getUUID(tool);
        var copy = BG2Data.statePosListFromNBTMapArray(world.getCopyPasteListAsNBTMap(id, false));
        h.assertTrue(copy.stream().filter(c -> c.state.is(Blocks.VOID_AIR)).count() == 40, "masked roundtrip");
        // A point exclusion must spare this block without suppressing excavation above it.
        req.putIntArray("removed", new int[]{0});
        h.assertTrue(library.apply(p, req, new CompoundTag(), "select"), "combined filter");
        var filtered = world.getCopyPasteListAsNBTMap(id, false);
        var restored = BG2Data.statePosListFromNBTMapArray(filtered);
        h.assertTrue(restored.getFirst().state.is(Blocks.VOID_AIR), "point became ordinary air");
        world.addToCopyPaste(id, restored);
        for (var point : BlockPos.betweenClosed(start, end))
            level.setBlockAndUpdate(point, Blocks.STONE.defaultBlockState());
        tool.getCapability(Capabilities.EnergyStorage.ITEM).receiveEnergy(100000, false);
        p.getInventory().add(new ItemStack(Blocks.GLASS, 6));
        if (!GadgetNBT.getPasteReplace(tool))
            GadgetNBT.toggleSetting(tool, GadgetNBT.ToggleableSettings.PASTE_REPLACE.getName());
        p.setPos(start.north(2).getCenter());
        GadgetNBT.setAnchorPos(tool, start.below());
        tool.use(level, p, hand);
        h.runAfterDelay(85, () -> {
            for (var point : BlockPos.betweenClosed(start, end)) {
                var rel = point.subtract(start);
                var expected = rel.getX() != rel.getZ() || point.equals(start) ? Blocks.STONE
                        : rel.getY() == 0 || point.equals(end) ? Blocks.GLASS : Blocks.AIR;
                h.assertTrue(level.getBlockState(point).is(expected), rel + " " + level.getBlockState(point));
            }
            h.assertTrue(p.getInventory().countItem(Blocks.GLASS.asItem()) == 1, "wrong cost");
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "areaMath")
    public static void removalRules(GameTestHelper h) {
        var player = BlueprintTests.survival(h, "RemovalRules");
        var cells = new ArrayList<StatePos>();
        var slab = Blocks.STONE_SLAB.defaultBlockState();
        for (var type : net.minecraft.world.level.block.state.properties.SlabType.values())
            cells.add(new StatePos(slab.setValue(net.minecraft.world.level.block.SlabBlock.TYPE, type),
                    BlockPos.ZERO.east(cells.size())));
        for (var block : java.util.List.of(Blocks.STONE_BRICKS, Blocks.OAK_STAIRS, Blocks.OAK_FENCE,
                Blocks.IRON_BARS, Blocks.OAK_TRAPDOOR, Blocks.OAK_DOOR, Blocks.TORCH, Blocks.OAK_SIGN,
                Blocks.RAIL, Blocks.FLOWER_POT, Blocks.LADDER, Blocks.AIR, Blocks.GLASS, Blocks.GLASS))
            cells.add(new StatePos(block.defaultBlockState(), BlockPos.ZERO.east(cells.size())));
        int count = cells.size() - 3;
        var source = BG2Data.statePosListToNBTMapArray(cells);
        var ids = new java.util.HashSet<String>();
        for (var cell : cells.subList(0, count)) ids.add(MaterialFilter.resource(cell.state, player).id());
        for (var rule : MaterialFilter.Removal.values()) for (boolean point : new boolean[]{true, false}) {
            var req = new CompoundTag();
            if (point) req.putIntArray("removed", java.util.stream.IntStream.range(0, count).toArray());
            else req.put("excluded", MaterialFilter.encode(ids));
            if (rule != MaterialFilter.Removal.AUTO) req.putString(MaterialFilter.Removal.KEY, rule.name());
            var mask = new BitSet();
            mask.set(count + 1);
            req.putByteArray(AreaMask.KEY, mask.toByteArray());
            var model = AreaMask.working(FilterRequest.read(req).apply(player, source));
            for (int i = 0; i < count; i++) {
                var state = cells.get(i).state;
                boolean full = state.is(Blocks.STONE_BRICKS) || state.is(Blocks.STONE_SLAB)
                        && state.getValue(net.minecraft.world.level.block.SlabBlock.TYPE)
                        == net.minecraft.world.level.block.state.properties.SlabType.DOUBLE;
                boolean skip = rule == MaterialFilter.Removal.SKIP || rule == MaterialFilter.Removal.AUTO && full;
                h.assertTrue(model.get(i).state.is(skip ? Blocks.VOID_AIR : Blocks.AIR), rule + " " + state);
            }
            h.assertTrue(model.get(count).state.is(Blocks.AIR) && model.get(count + 1).state.is(Blocks.VOID_AIR)
                    && model.getLast().state.is(Blocks.GLASS), "air, mask or block changed");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "editorTunnel", timeoutTicks = 160)
    public static void editorTunnel(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var p = BlueprintTests.survival(h, "EditorTunnel");
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
        p.setItemInHand(InteractionHand.MAIN_HAND, tool);
        var catalog = Catalog.get(p.server, GadgetNBT.getUUID(tool));
        var library = new Library(p, tool, 2);
        var row = catalog.create("", "Slope", false);
        var cells = new ArrayList<StatePos>();
        for (var point : BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(3, 2, 1))) {
            var block = point.getY() != 1 ? Blocks.AIR : switch (point.getX()) {
                case 0 -> Blocks.TORCH;
                case 1 -> Blocks.GLASS;
                case 2 -> Blocks.AIR;
                default -> Blocks.VOID_AIR;
            };
            cells.add(new StatePos(block.defaultBlockState(), point.immutable()));
        }
        var model = BG2Data.statePosListToNBTMapArray(cells);
        catalog.store(row, model);
        catalog.rows.put(row.getString("id"), row);
        var preview = new CompoundTag();
        preview.put("data", model);
        var selection = new PreviewSelection(message -> {});
        selection.load(preview, p, false);
        var grid = selection.grid();
        var draft = new AreaDraft(grid, selection.area(), selection.fill(), selection.air(), 1);
        for (int layer : new int[]{0, 2}) {
            draft.setLayer(layer);
            draft.begin(0, AreaDraft.Tool.RECTANGLE, true);
            draft.drag(grid.plane() - 1);
            draft.release();
        }
        draft.setLayer(1);
        draft.begin(1, AreaDraft.Tool.AIR, false);
        draft.begin(2, AreaDraft.Tool.ERASER, false);
        draft.setLayer(0);
        draft.undo();
        h.assertTrue(draft.layer() == 1 && !draft.hidden(10) && draft.clears(9), "undo layer");
        h.assertTrue(selection.applyArea(draft.area(), draft.plan(), draft.air(), p), "air edit");
        selection.toggle(selection.materials().stream().filter(m -> m.id().equals("minecraft:torch")).findFirst().orElseThrow());
        h.assertTrue(selection.size() == 1 && selection.result(8, null) == PreviewSelection.Cell.AIR
                && selection.result(9, null) == PreviewSelection.Cell.AIR
                && selection.result(11, null) == PreviewSelection.Cell.SKIP, "air or skip prediction");
        selection.changeRule(MaterialFilter.Removal.SKIP);
        h.assertTrue(selection.result(8, null) == PreviewSelection.Cell.SKIP
                && selection.result(9, null) == PreviewSelection.Cell.AIR, "filter overrode manual air");
        selection.changeRule(MaterialFilter.Removal.AUTO);
        var req = new CompoundTag();
        req.putString("id", row.getString("id"));
        selection.writeFilter(req);
        h.assertTrue(library.apply(p, req, new CompoundTag(), "select"), "activate edits");
        var response = new CompoundTag();
        h.assertTrue(library.apply(p, req, response, "preview"), "active preview");
        selection.load(response, p, true);
        h.assertTrue(selection.air().equals(draft.air()) && selection.size() == 1, "active edit lost");
        req.putString("name", "Edited slope");
        h.assertTrue(library.apply(p, req, new CompoundTag(), "variant"), "save slope");
        var saved = catalog.read(catalog.named("", "Edited slope"));
        var export = new CompoundTag();
        export.putString("id", GadgetStorage.selected(tool));
        var shared = new CompoundTag();
        h.assertTrue(library.apply(p, export, shared, "share"), "share slope");
        var decoded = ShareCode.decode(shared.getString("code"), level).data();
        h.assertTrue(AreaMask.working(saved).equals(AreaMask.working(decoded)), "BP1 leaked hidden blocks");
        var invalid = new BitSet();
        invalid.set(grid.volume());
        export.putByteArray(AreaMask.AIR, invalid.toByteArray());
        h.assertTrue(!library.apply(p, export, new CompoundTag(), "select"), "out-of-range air accepted");
        preview.put("data", saved);
        selection.load(preview, p, false);
        h.assertTrue(!selection.edited() && selection.air().get(9) && selection.size() == 1, "reopen slope");
        for (int i = 0; i < 4; i++) {
            selection.transform(BlueprintTransform.RIGHT, p);
            var rotated = new CompoundTag();
            selection.writeFilter(rotated);
            var working = AreaMask.working(FilterRequest.read(rotated).apply(p, saved));
            for (var c : working) {
                var predicted = selection.result(selection.grid().index(c.pos, selection.min()), null);
                h.assertTrue(c.state.is(switch (predicted) {
                    case AIR -> Blocks.AIR;
                    case SKIP -> Blocks.VOID_AIR;
                    default -> Blocks.GLASS;
                }), "rotated prediction " + c.pos);
            }
        }
        var brush = new AreaDraft(grid, selection.area(), selection.fill(), selection.air(), 1);
        brush.setLayer(1);
        brush.begin(1, AreaDraft.Tool.BRUSH, false);
        h.assertTrue(selection.applyArea(brush.area(), brush.plan(), brush.air(), p)
                && selection.size() == 2, "restore underlying glass");
        var start = h.absolutePos(new BlockPos(2, 8, 2));
        for (var cell : cells) level.setBlockAndUpdate(start.offset(cell.pos), Blocks.STONE.defaultBlockState());
        tool.getCapability(Capabilities.EnergyStorage.ITEM).receiveEnergy(100000, false);
        p.getInventory().add(new ItemStack(Blocks.GLASS));
        if (!GadgetNBT.getPasteReplace(tool))
            GadgetNBT.toggleSetting(tool, GadgetNBT.ToggleableSettings.PASTE_REPLACE.getName());
        p.setPos(start.north(2).getCenter());
        GadgetNBT.setAnchorPos(tool, start.below());
        tool.use(level, p, InteractionHand.MAIN_HAND);
        h.runAfterDelay(90, () -> {
            for (var c : cells) {
                var expected = c.pos.getY() != 1 || c.pos.getX() == 3 ? Blocks.STONE
                        : c.pos.equals(new BlockPos(1, 1, 1)) ? Blocks.GLASS : Blocks.AIR;
                h.assertTrue(level.getBlockState(start.offset(c.pos)).is(expected), "slope mismatch " + c.pos);
            }
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "tunnel", timeoutTicks = 160)
    public static void tunnel(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var p = BlueprintTests.survival(h, "Tunnel");
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
        p.setItemInHand(InteractionHand.MAIN_HAND, tool);
        var catalog = Catalog.get(p.server, GadgetNBT.getUUID(tool));
        var library = new Library(p, tool, 2);
        var row = catalog.create("", "Tunnel", false);
        var cells = new ArrayList<StatePos>();
        for (var block : java.util.List.of(Blocks.AIR, Blocks.TORCH, Blocks.STONE_BRICKS, Blocks.GLASS))
            cells.add(new StatePos(block.defaultBlockState(), BlockPos.ZERO.east(cells.size())));
        catalog.store(row, BG2Data.statePosListToNBTMapArray(cells));
        catalog.rows.put(row.getString("id"), row);
        var req = new CompoundTag();
        req.putString("id", row.getString("id"));
        req.put("excluded", MaterialFilter.encode(java.util.List.of("minecraft:torch", "minecraft:stone_bricks")));
        req.putString("name", "Tunnel Auto");
        h.assertTrue(library.apply(p, req, new CompoundTag(), "variant"), "save tunnel");
        var reopen = new CompoundTag();
        reopen.putString("id", catalog.named("", "Tunnel Auto").getString("id"));
        h.assertTrue(library.apply(p, reopen, new CompoundTag(), "select"), "load tunnel");
        tool.getCapability(Capabilities.EnergyStorage.ITEM).receiveEnergy(100000, false);
        p.getInventory().add(new ItemStack(Blocks.GLASS, 2));
        var start = h.absolutePos(new BlockPos(2, 8, 2));
        p.setPos(start.north(2).getCenter());
        for (int z : new int[]{0, 3}) {
            var pos = start.south(z);
            for (int i = 0; i < 3; i++) level.setBlockAndUpdate(pos.east(i), Blocks.STONE.defaultBlockState());
            if (GadgetNBT.getPasteReplace(tool) != (z == 0))
                GadgetNBT.toggleSetting(tool, GadgetNBT.ToggleableSettings.PASTE_REPLACE.getName());
            GadgetNBT.setAnchorPos(tool, pos.below());
            tool.use(level, p, InteractionHand.MAIN_HAND);
        }
        h.runAfterDelay(90, () -> {
            for (int z : new int[]{0, 3}) for (int i = 0; i < 4; i++) {
                var expected = i == 3 ? Blocks.GLASS : z == 0 && i < 2 ? Blocks.AIR : Blocks.STONE;
                var actual = level.getBlockState(start.south(z).east(i));
                h.assertTrue(actual.is(expected), "tunnel " + i + "/" + z + " " + actual);
            }
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "areaMath")
    public static void customArea(GameTestHelper h) {
        var p = BlueprintTests.survival(h, "AreaEdit");
        var cells = new ArrayList<StatePos>();
        for (var point : BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(39, 1, 25)))
            cells.add(new StatePos(
                    Blocks.STONE.defaultBlockState(), point.immutable()));
        var preview = new CompoundTag();
        var model = BG2Data.statePosListToNBTMapArray(cells);
        preview.put("data", model);
        var selection = new PreviewSelection(s -> {});
        selection.load(preview, p, false);
        var mask = selection.grid().diagonal(true, 3);
        h.assertTrue(selection.grid().diagonalShape(mask) == -3, "saved width");
        mask.clear(0, 3);
        h.assertTrue(selection.grid().diagonalShape(mask) == 0, "freehand treated as diagonal");
        h.assertTrue(mask.cardinality() > MaterialFilter.LIMIT && selection.applyArea(mask), "large area");
        int cost = 2080 - mask.cardinality();
        for (int i = 0; i < 4; i++) {
            selection.transform(BlueprintTransform.RIGHT, p);
            var request = new CompoundTag();
            selection.writeFilter(request);
            var saved = FilterRequest.read(request).apply(p, model);
            h.assertTrue(AreaMask.working(saved).stream().filter(c -> !c.state.isAir()).count() == cost
                    && selection.size() == cost, "client/server disagreement");
        }
        h.assertTrue(selection.area().equals(mask), "round trip");
        mask.set(0, 2080);
        h.assertTrue(!selection.applyArea(mask) && selection.size() == cost, "accepted empty mask");
        mask.set(2080);
        h.assertTrue(AreaMask.attach(model, mask) == null, "accepted invalid bounds");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "areaMath")
    public static void draftStrokes(GameTestHelper h) {
        var grid = new AreaMask(5, 3, 3);
        var original = new BitSet();
        var draft = new AreaDraft(grid, original, FillPlan.NONE, 1);
        draft.begin(0, AreaDraft.Tool.RECTANGLE, true);
        draft.drag(14);
        draft.drag(6);
        draft.release();
        h.assertTrue(draft.included() == 33 && !draft.hidden(14) && draft.hidden(36), "rectangle shrink");
        draft.setLayer(1);
        draft.begin(0, AreaDraft.Tool.FILL, false);
        draft.drag(4);
        draft.release();
        h.assertTrue(draft.plan().cells().cardinality() == 5 && draft.hidden(0)
                && !draft.hidden(15) && draft.hidden(30), "fill interpolation or layer leak");
        draft.material(Blocks.DIRT);
        draft.undo();
        h.assertTrue(draft.material() == Blocks.COBBLESTONE && draft.placeholder(19), "material undo");
        draft.undo();
        h.assertTrue(draft.plan().cells().isEmpty() && draft.hidden(15), "stroke undo");
        draft.preset(0);
        h.assertTrue(draft.allIncluded() && draft.included() == 37, "layer reset");
        draft.columns();
        draft.undo();
        draft.undo();
        h.assertTrue(draft.allIncluded() && original.isEmpty(), "draft mutated source");
        h.succeed();
    }
}
