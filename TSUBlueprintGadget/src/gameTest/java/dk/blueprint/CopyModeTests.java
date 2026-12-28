package dk.blueprint;

import com.direwolf20.buildinggadgets2.api.gadgets.GadgetModes;
import com.direwolf20.buildinggadgets2.api.gadgets.GadgetTarget;
import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import net.neoforged.neoforge.capabilities.Capabilities;
import com.direwolf20.buildinggadgets2.setup.Registration;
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

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class CopyModeTests {
    @GameTest(template = "empty", batch = "mode_registry")
    public static void shapeRouting(GameTestHelper h) {
        var player = BlueprintTests.survival(h, "ShapePicker");
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
        player.setItemInHand(InteractionHand.MAIN_HAND, tool);
        var build = Construction.shapes(false);
        var exchange = Construction.shapes(true);
        for (var target : java.util.List.of(GadgetMode.BUILDING, GadgetMode.EXCHANGING)) {
            for (var shape : target == GadgetMode.BUILDING ? build : exchange) {
                Library.handle(player, target.request(shape, false));
                h.assertTrue(target.matches(tool) && GadgetNBT.getMode(tool) == shape, "wrong shape " + shape.getId());
            }
        }
        Library.handle(player, GadgetMode.EXCHANGING.request(build.getLast(), false));
        h.assertTrue(GadgetNBT.getMode(tool) == exchange.getLast(), "building-only shape accepted");
        Library.handle(player, GadgetMode.COPYING.request(exchange.getFirst(), false));
        h.assertTrue(GadgetMode.EXCHANGING.matches(tool), "shape in copy mode accepted");
        Library.handle(player, GadgetMode.BUILDING.request(null, false));
        h.assertTrue(GadgetNBT.getMode(tool) == build.getLast(), "last building shape lost");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "building", timeoutTicks = 120)
    public static void buildInSurvival(GameTestHelper h) {
        var player = BlueprintTests.survival(h, "Builder");
        var level = h.getLevel();
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
        player.setItemInHand(InteractionHand.MAIN_HAND, tool);
        var energy = tool.getCapability(Capabilities.EnergyStorage.ITEM);
        int charged = energy.receiveEnergy(10000, false);
        player.getInventory().setItem(1, new ItemStack(Blocks.GLASS, 8));
        var origin = h.absolutePos(new BlockPos(2, 8, 2));
        level.setBlockAndUpdate(origin, Blocks.STONE.defaultBlockState());
        player.setXRot(90);
        player.setPos(origin.above(3).getBottomCenter());
        player.setOldPosAndRot();
        GadgetNBT.setMode(tool, Construction.lastShape(tool));
        GadgetNBT.setToolRange(tool, 1);
        GadgetNBT.setGadgetBlockState(tool, Blocks.GLASS.defaultBlockState());
        tool.use(level, player, InteractionHand.MAIN_HAND);
        h.runAfterDelay(60, () -> {
            h.assertTrue(level.getBlockState(origin.above()).is(Blocks.GLASS), "no glass above stone");
            h.assertTrue(player.getInventory().countItem(Blocks.GLASS.asItem()) == 7, "material cost");
            h.assertTrue(energy.getEnergyStored() < charged, "no energy spent");
            h.assertTrue(!Library.active(tool), "building created a blueprint");
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "exchange", timeoutTicks = 160)
    public static void exchangeInSurvival(GameTestHelper h) {
        var player = BlueprintTests.survival(h, "Exchanger");
        var level = h.getLevel();
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
        player.setItemInHand(InteractionHand.MAIN_HAND, tool);
        var energy = tool.getCapability(Capabilities.EnergyStorage.ITEM);
        int charged = energy.receiveEnergy(10000, false);
        player.getInventory().setItem(1, new ItemStack(Blocks.GLASS, 8));
        var origin = h.absolutePos(new BlockPos(2, 8, 2));
        level.setBlockAndUpdate(origin, Blocks.COBBLESTONE.defaultBlockState());
        player.setXRot(90);
        player.setPos(origin.above(3).getBottomCenter());
        player.setOldPosAndRot();
        var request = new CompoundTag();
        request.putString("op", "gMode");
        request.putString("mode", "EXCHANGING");
        request.putString("shape", "bad:id");
        Library.handle(player, request);
        h.assertTrue(GadgetMode.BLUEPRINTS.matches(tool), "invalid shape accepted");
        request.remove("shape");
        Library.handle(player, request);
        h.assertTrue(GadgetNBT.getMode(tool).isExchanging && !Blueprint.supportsPaste(tool), "exchange mode");
        GadgetNBT.setToolRange(tool, 1);
        GadgetNBT.setGadgetBlockState(tool, Blocks.GLASS.defaultBlockState());
        tool.use(level, player, InteractionHand.MAIN_HAND);
        h.runAfterDelay(60, () -> {
            h.assertTrue(level.getBlockState(origin).is(Blocks.GLASS), "not exchanged " + level.getBlockState(origin));
            h.assertTrue(player.getInventory().countItem(Blocks.GLASS.asItem()) == 7, "material cost");
            h.assertTrue(energy.getEnergyStored() < charged, "no energy spent");
            h.assertTrue(!Library.active(tool), "building created a blueprint");
            h.assertTrue(charged - energy.getEnergyStored() == Registration.Exchanging_Gadget.get().getEnergyCost(),
                    "wrong exchange cost");
            GadgetNBT.setMode(tool, new Paste());
            ((Blueprint.Gadget) tool.getItem()).undo(level, player, tool);
            h.runAfterDelay(60, () -> {
                h.assertTrue(level.getBlockState(origin).is(Blocks.COBBLESTONE), "undo after switching " + level.getBlockState(origin));
                h.succeed();
            });
        });
    }

    @GameTest(template = "empty", batch = "local_copy")
    public static void oneGadget(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var player = BlueprintTests.survival(h, "CopyBuilder");
        var hand = InteractionHand.MAIN_HAND;
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
        player.setItemInHand(hand, tool);
        var id = GadgetNBT.getUUID(tool);
        var world = BG2Data.get(player.server.overworld());
        h.assertTrue(GadgetNBT.getMode(tool) instanceof Paste, "default mode");
        h.assertTrue(new Library(player, tool, 2).inventoryTemplates(player).isEmpty(), "empty buffer");

        var start = h.absolutePos(new BlockPos(1, 8, 1));
        var end = start.east();
        level.setBlockAndUpdate(start, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(end, Blocks.OAK_PLANKS.defaultBlockState());
        GadgetNBT.setMode(tool, new Copy());
        h.assertTrue(GadgetNBT.getMode(tool) instanceof Copy, "BG2 did not switch");
        var paste = GadgetMode.BLUEPRINTS.request(null, false);
        paste.putString("mode", GadgetCopy.PASTE);
        GadgetMode.handle(player, paste);
        h.assertTrue(GadgetMode.COPYING.matches(tool) && !Library.active(tool), "empty paste");
        // BG2 вызывает pick с partialTick = 0. Синхронизируем позицию перед каждым кликом.
        player.setXRot(90);
        player.setPos(start.above().getBottomCenter());
        player.setOldPosAndRot();
        tool.use(level, player, hand);
        h.assertTrue(GadgetNBT.getCopyStartPos(tool).equals(start), "first corner");
        player.setPos(end.above().getBottomCenter());
        player.setShiftKeyDown(true);
        player.setOldPosAndRot();
        tool.use(level, player, hand);
        player.setShiftKeyDown(false);
        h.assertTrue(GadgetNBT.getCopyEndPos(tool).equals(end), "second corner");
        h.assertTrue(!Library.active(tool), "copy auto-activated");
        GadgetMode.handle(player, paste);
        h.assertTrue(GadgetCopy.direct(tool) && Library.active(tool) && GadgetNBT.getMode(tool) instanceof Paste
                && world.getCopyPasteList(GadgetNBT.getUUID(tool), false).size() == 2, "paste without library");
        var tab = GadgetMode.COPYING.request(null, false);
        var directVersion = GadgetNBT.getCopyUUID(tool);
        GadgetMode.handle(player, tab);
        h.assertTrue(GadgetCopy.direct(tool) && directVersion.equals(GadgetNBT.getCopyUUID(tool)), "tab reset paste");
        GadgetMode.handle(player, GadgetMode.BUILDING.request(null, false));
        GadgetMode.handle(player, tab);
        h.assertTrue(GadgetCopy.direct(tool) && GadgetNBT.getMode(tool) instanceof Paste, "paste not remembered");
        var copy = tab.copy();
        copy.putString("mode", GadgetCopy.COPY);
        GadgetMode.handle(player, copy);
        GadgetMode.handle(player, tab);
        GadgetMode.handle(player, GadgetMode.BUILDING.request(null, false));
        GadgetMode.handle(player, tab);
        h.assertTrue(GadgetMode.COPYING.matches(tool), "copy not remembered");
        h.assertTrue(id.equals(GadgetNBT.getUUID(tool)) && !Library.active(tool), "copy after paste");
        GadgetNBT.setMode(tool, new Paste());
        var library = new Library(player, tool, 2);
        var sources = library.inventoryTemplates(player);
        h.assertTrue(sources.size() == 1 && sources.getCompound(0).getString("id").equals(GadgetCopy.SOURCE),
                "local copy missing " + sources);
        var req = new CompoundTag();
        req.putString("id", GadgetCopy.SOURCE);
        var preview = new CompoundTag();
        h.assertTrue(library.apply(player, req, preview, "templatePreview"), "local preview");
        h.assertTrue(preview.getCompound("data").getIntArray("statelist").length == 2, "wrong bounds");
        h.assertTrue(!library.apply(player, req, new CompoundTag(), "load"), "accepted unnamed copy");
        req.putString("name", "Two blocks");
        h.assertTrue(library.apply(player, req, new CompoundTag(), "loadAs"), "save copy");
        var active = GadgetStorage.selected(tool);
        var version = GadgetNBT.getCopyUUID(tool);
        h.assertTrue(!active.isEmpty(), "missing active blueprint");

        level.setBlockAndUpdate(end, Blocks.GOLD_BLOCK.defaultBlockState());
        GadgetNBT.setMode(tool, new Copy());
        player.setShiftKeyDown(true);
        player.setOldPosAndRot();
        tool.use(level, player, hand);
        player.setShiftKeyDown(false);
        GadgetMode.handle(player, paste);
        h.assertTrue(GadgetCopy.direct(tool) && !version.equals(GadgetNBT.getCopyUUID(tool))
                && world.getCopyPasteList(GadgetNBT.getUUID(tool), false).get(1).state.is(Blocks.GOLD_BLOCK),
                "paste did not select latest copy");
        GadgetMode.handle(player, GadgetMode.BLUEPRINTS.request(null, false));
        h.assertTrue(id.equals(GadgetNBT.getUUID(tool)), "library UUID changed");
        h.assertTrue(GadgetStorage.selected(tool).equals(active) && GadgetNBT.getCopyUUID(tool).equals(version)
                && world.getCopyPasteList(id, false).get(1).state.is(Blocks.OAK_PLANKS), "active overwritten");
        var again = new Library(player, tool, 2);
        h.assertTrue(again.inventoryTemplates(player).size() == 1, "duplicate buffers");
        h.assertTrue(again.apply(player, req, preview, "templatePreview")
                && BG2Data.statePosListFromNBTMapArray(preview.getCompound("data")).get(1).state.is(Blocks.GOLD_BLOCK),
                "stale buffer");
        var template = new ItemStack(Registration.Template.get());
        world.addToCopyPaste(GadgetNBT.setUUID(template), world.getCopyPasteList(id, false));
        player.getInventory().setItem(12, template);
        var mixed = new Library(player, tool, 2).inventoryTemplates(player);
        h.assertTrue(mixed.size() == 2 && mixed.getCompound(0).getString("id").equals(GadgetCopy.SOURCE)
                && mixed.getCompound(1).getString("id").equals("12"), "local copy must precede inventory");
        var another = new ItemStack(tool.getItem());
        h.assertTrue(!GadgetNBT.getUUID(GadgetCopy.buffer(another)).equals(GadgetNBT.getUUID(GadgetCopy.buffer(tool))),
                "two gadgets share a copy buffer");
        var gadget = (Blueprint.Gadget) tool.getItem();
        var ordinary = new ItemStack(Registration.CopyPaste_Gadget.get());
        var base = GadgetModes.INSTANCE.getModesForGadget(GadgetTarget.COPYPASTE);
        h.assertTrue(base.size() == 2 && Construction.current(ordinary) == null, "ordinary gadget changed");
        gadget.rotateModes(tool);
        h.assertTrue(GadgetMode.COPYING.matches(tool), "rotation to copy");
        gadget.rotateModes(tool);
        var first = Construction.current(tool);
        h.assertTrue(first != null && !Blueprint.supportsPaste(tool), "rotation to building");
        var shapes = Construction.shapes(false);
        h.assertTrue(shapes.size() == 8 && Construction.shapes(true).size() == 4, "shape lists");
        var shape = shapes.stream().filter(m -> !(m instanceof Copy) && !(m instanceof Paste)
                && !m.getId().equals(first.getId())).findFirst().orElseThrow();
        GadgetNBT.setMode(tool, shape);
        GadgetNBT.setToolRange(tool, 5);
        player.setShiftKeyDown(true);
        player.setPos(end.above().getBottomCenter());
        player.setOldPosAndRot();
        tool.use(level, player, hand);
        player.setShiftKeyDown(false);
        h.assertTrue(GadgetNBT.getGadgetBlockState(tool).is(Blocks.GOLD_BLOCK), "select building block");
        gadget.rotateModes(tool);
        h.assertTrue(GadgetMode.EXCHANGING.matches(tool), "rotation to exchange");
        gadget.rotateModes(tool);
        h.assertTrue(GadgetMode.TERRAIN.matches(tool), "rotation to terrain");
        gadget.rotateModes(tool);
        h.assertTrue(GadgetNBT.getMode(tool) instanceof Paste && GadgetStorage.selected(tool).equals(active)
                && GadgetNBT.getCopyUUID(tool).equals(version), "construction replaced active blueprint");
        h.assertTrue(Construction.lastShape(tool).getId().equals(shape.getId())
                && GadgetNBT.getToolRange(tool) == 5,
                "shape or range lost");
        h.assertTrue(again.apply(player, req, preview, "templatePreview")
                && BG2Data.statePosListFromNBTMapArray(preview.getCompound("data")).get(1).state.is(Blocks.GOLD_BLOCK),
                "construction replaced the last copy");
        GadgetMode.handle(player, GadgetMode.COPYING.request(null, false));
        GadgetMode.handle(player, paste);
        var restored = ItemStack.parseOptional(level.registryAccess(),
                (CompoundTag) tool.save(level.registryAccess()));
        player.setItemInHand(hand, restored);
        var dest = start.south(5);
        level.setBlockAndUpdate(dest.below(), Blocks.STONE.defaultBlockState());
        restored.getCapability(Capabilities.EnergyStorage.ITEM).receiveEnergy(2000000, false);
        player.getInventory().setItem(1, new ItemStack(Blocks.STONE));
        player.getInventory().setItem(2, new ItemStack(Blocks.GOLD_BLOCK));
        player.setPos(dest.north(2).getCenter());
        GadgetNBT.setAnchorPos(restored, dest.below());
        restored.use(level, player, hand);
        h.runAfterDelay(35, () -> {
            h.assertTrue(level.getBlockState(dest).is(Blocks.STONE)
                    && level.getBlockState(dest.east()).is(Blocks.GOLD_BLOCK), "wrong paste after reload");
            GadgetMode.handle(player, GadgetMode.BLUEPRINTS.request(null, false));
            h.assertTrue(GadgetNBT.getUUID(restored).equals(id) && GadgetNBT.getCopyUUID(restored).equals(version)
                    && world.getCopyPasteList(id, false).get(1).state.is(Blocks.OAK_PLANKS), "library after reload");
            h.succeed();
        });
    }
}
