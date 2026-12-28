package dk.blueprint;

import com.direwolf20.buildinggadgets2.setup.BG2DataComponents;
import com.direwolf20.buildinggadgets2.setup.Registration;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class GadgetRecipeTests {
    @GameTest(template = "empty", batch = "craft")
    public static void chargeTransfer(GameTestHelper h) {
        var level = h.getLevel();
        var copy = new ItemStack(Registration.CopyPaste_Gadget.get());
        var build = new ItemStack(Registration.Building_Gadget.get());
        var manager = new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.parse("buildinggadgets2:template_manager")));
        var chest = new ItemStack(Items.CHEST);
        var exchange = new ItemStack(Registration.Exchanging_Gadget.get());
        var c = exchange.getCapability(Capabilities.EnergyStorage.ITEM);
        var input = CraftingInput.of(3, 2, List.of(manager, copy, chest, build, exchange, ItemStack.EMPTY));
        var match = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level).orElseThrow();
        var recipe = match.value();
        h.assertTrue(recipe instanceof GadgetRecipe, "wrong recipe");
        h.assertTrue(!recipe.matches(CraftingInput.of(2, 2,
                List.of(manager, copy, chest, build)), level), "missing exchanger accepted");
        var a = build.getCapability(Capabilities.EnergyStorage.ITEM);
        var b = copy.getCapability(Capabilities.EnergyStorage.ITEM);
        var empty = recipe.assemble(input, level.registryAccess());
        var output = empty.getCapability(Capabilities.EnergyStorage.ITEM);
        h.assertTrue(empty.getItem() instanceof Blueprint.Gadget && output.getEnergyStored() == 0,
                "empty gadgets produced energy");
        h.assertTrue(output.getMaxEnergyStored() == a.getMaxEnergyStored() + b.getMaxEnergyStored() + c.getMaxEnergyStored(), "wrong capacity");
        a.receiveEnergy(12345, false);
        b.receiveEnergy(67890, false);
        c.receiveEnergy(2345, false);
        var spread = CraftingInput.of(3, 3, List.of(build, ItemStack.EMPTY, chest, ItemStack.EMPTY,
                exchange, ItemStack.EMPTY, copy, ItemStack.EMPTY, manager));
        h.assertTrue(recipe.matches(spread, level), "3x3 layout rejected");
        for (int i = 0; i < 2; i++) {
            var partial = recipe.assemble(spread, level.registryAccess());
            h.assertTrue(partial.getCapability(Capabilities.EnergyStorage.ITEM).getEnergyStored() == 82580,
                    "partial charge lost");
            h.assertTrue(!partial.has(BG2DataComponents.GADGET_UUID), "inherited gadget identity");
        }
        h.assertTrue(a.getEnergyStored() == 12345 && b.getEnergyStored() == 67890 && c.getEnergyStored() == 2345, "preview drained input");
        a.receiveEnergy(Integer.MAX_VALUE, false);
        b.receiveEnergy(Integer.MAX_VALUE, false);
        c.receiveEnergy(Integer.MAX_VALUE, false);
        var full = recipe.assemble(input, level.registryAccess()).getCapability(Capabilities.EnergyStorage.ITEM);
        h.assertTrue(full.getEnergyStored() == full.getMaxEnergyStored(), "full inputs lost charge");
        h.assertTrue(output.getEnergyStored() == 0, "shared preview stack");
        h.assertTrue(recipe.getRemainingItems(input).stream().allMatch(ItemStack::isEmpty), "ingredient returned");
        System.out.println("Blueprint crafting PASSED " + full.getEnergyStored() + "/" + full.getMaxEnergyStored());
        h.succeed();
    }
}
