package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.setup.ModSetup;
import com.direwolf20.buildinggadgets2.setup.Registration;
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
public class InventoryTests {
    @GameTest(template = "empty")
    public static void creativeTab(GameTestHelper h) {
        var tab = ModSetup.TAB_BUILDINGGADGETS2.get();
        var level = h.getLevel();
        var params = new CreativeModeTab.ItemDisplayParameters(
                level.enabledFeatures(), false, level.registryAccess());
        // Reopening the tab must not accumulate duplicate stacks.
        for (int pass = 0; pass < 2; pass++) {
            tab.buildContents(params);
            for (var entries : List.of(tab.getDisplayItems(), tab.getSearchTabDisplayItems())) {
                var gadgets = entries.stream()
                        .filter(stack -> stack.getItem() instanceof Blueprint.Gadget)
                        .toList();
                h.assertTrue(gadgets.size() == 1, "expected one Blueprint Gadget in BG2 tab/search");
                var energy = gadgets.getFirst().getCapability(Capabilities.EnergyStorage.ITEM);
                h.assertTrue(
                        energy != null
                                && energy.getMaxEnergyStored() > 0
                                && energy.getEnergyStored() == energy.getMaxEnergyStored(),
                        "creative gadget should be fully charged");
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void inventoryImport(GameTestHelper h) throws Exception {
        var p = BlueprintTests.survival(h, "Collector");
        var tool =
                new ItemStack(
                        BuiltInRegistries.ITEM.get(
                                ResourceLocation.parse("blueprint_gadget:blueprint_gadget")));
        p.setItemInHand(InteractionHand.MAIN_HAND, tool);
        var bg = BG2Data.get(p.server.overworld());
        var inv = p.getInventory();
        var original = new ItemStack(Registration.Template.get());
        GadgetNBT.setTemplateName(original, "Road");
        GadgetNBT.setCopyUUID(original);
        var uuid = GadgetNBT.getUUID(original);
        bg.addToCopyPaste(
                uuid,
                new ArrayList<>(
                        List.of(new StatePos(Blocks.STONE.defaultBlockState(), BlockPos.ZERO))));
        var before = original.copy();
        inv.setItem(12, original);
        inv.setItem(13, new ItemStack(Registration.Redprint.get()));
        inv.setItem(14, new ItemStack(Registration.Template.get()));
        inv.setItem(15, new ItemStack(Items.PAPER));
        var second = original.copy();
        bg.addToCopyPaste(
                GadgetNBT.setUUID(second),
                new ArrayList<>(
                        List.of(
                                new StatePos(
                                        Blocks.GOLD_BLOCK.defaultBlockState(), BlockPos.ZERO))));
        p.setItemInHand(InteractionHand.OFF_HAND, second);

        var lib = new Library(p, tool, 2);
        var candidates = lib.inventoryTemplates(p);
        h.assertTrue(candidates.size() == 2, "only ordinary filled templates");
        var catalog = Catalog.get(p.server, GadgetNBT.getUUID(tool));
        var folder = catalog.create("", "Town", true);
        catalog.rows.put(folder.getString("id"), folder);
        var req = new CompoundTag();
        req.putString("parent", folder.getString("id"));
        var out = new CompoundTag();
        for (String id : List.of("13", "14", "15", uuid.toString(), "-1")) {
            req.putString("id", id);
            h.assertTrue(!lib.apply(p, req, out, "load"), "invalid source " + id);
        }
        req.putString("id", "12");
        h.assertTrue(
                lib.apply(p, req, out, "templatePreview") && !Library.active(tool),
                "preview changed selection");
        inv.setItem(12, second.copy());
        h.assertTrue(!lib.apply(p, req, out, "load"), "replaced template accepted");
        inv.setItem(12, original);
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        h.assertTrue(!lib.apply(p, req, out, "load"), "missing gadget accepted");
        p.setItemInHand(InteractionHand.MAIN_HAND, tool);
        h.assertTrue(lib.apply(p, req, new CompoundTag(), "load"), "inventory import failed");
        h.assertTrue(
                ItemStack.matches(before, inv.getItem(12)) && Library.active(tool),
                "original changed");
        var row = catalog.named(folder.getString("id"), "Road");
        h.assertTrue(row != null && catalog.named("", "Road") == null, "wrong folder");
        bg.getCopyPasteList(GadgetNBT.getUUID(tool), false).getFirst().state =
                Blocks.DIRT.defaultBlockState();
        h.assertTrue(
                bg.getCopyPasteList(uuid, false).getFirst().state.is(Blocks.STONE),
                "aliased original");
        h.assertTrue(
                BG2Data.statePosListFromNBTMapArray(catalog.read(row))
                        .getFirst()
                        .state
                        .is(Blocks.STONE),
                "aliased library");
        var again = new Library(p, tool, 2);
        again.inventoryTemplates(p);
        req.putString("id", "40");
        out = new CompoundTag();
        h.assertTrue(
                again.apply(p, req, out, "load")
                        && out.contains("conflict")
                        && catalog.rows.size() == 2,
                "name collision");
        req.putString("id", "12");
        h.assertTrue(!again.apply(p, req, new CompoundTag(), "replace"), "swapped conflict source");
        req.putString("id", "40");
        h.assertTrue(again.apply(p, req, new CompoundTag(), "duplicate"), "duplicate failed");
        h.assertTrue(catalog.named(folder.getString("id"), "Road (2)") != null, "missing copy");
        var replace = new Library(p, tool, 2);
        replace.inventoryTemplates(p);
        h.assertTrue(
                replace.apply(p, req, new CompoundTag(), "load")
                        && replace.apply(p, req, new CompoundTag(), "replace"),
                "replace failed");
        h.assertTrue(
                BG2Data.statePosListFromNBTMapArray(catalog.read(row))
                        .getFirst()
                        .state
                        .is(Blocks.GOLD_BLOCK),
                "wrong replacement");
        h.assertTrue(
                ItemStack.matches(before, inv.getItem(12)) && p.getOffhandItem() == second,
                "templates not preserved");
        var manage = new Library(p, tool, 2);
        manage.inventoryTemplates(p);
        req.putString("name", "Bridge");
        h.assertTrue(manage.apply(p, req, new CompoundTag(), "loadAs"), "save as");
        var copy = catalog.named(folder.getString("id"), "Bridge");
        req.putString("id", copy.getString("id"));
        req.putString("name", "Bridge A");
        h.assertTrue(
                manage.apply(p, req, new CompoundTag(), "rename")
                        && "Bridge A".equals(GadgetNBT.getTemplateName(tool)),
                "rename active");
        req.putString("parent", "");
        h.assertTrue(
                manage.apply(p, req, new CompoundTag(), "move")
                        && catalog.named("", "Bridge A") == copy,
                "move to root");
        h.assertTrue(
                manage.apply(p, req, new CompoundTag(), "delete")
                        && !Library.active(tool)
                        && catalog.named("", "Bridge A") == null,
                "delete active");
        h.assertTrue(
                "Road".equals(GadgetNBT.getTemplateName(second))
                        && catalog.named(folder.getString("id"), "Road") == row,
                "source lost");
        h.succeed();
    }
}
