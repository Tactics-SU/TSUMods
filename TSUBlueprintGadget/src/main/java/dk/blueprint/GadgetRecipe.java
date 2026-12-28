package dk.blueprint;

import com.direwolf20.buildinggadgets2.setup.BG2DataComponents;
import com.direwolf20.buildinggadgets2.setup.Registration;
import com.mojang.serialization.MapCodec;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Обычный бесформенный рецепт с динамическим зарядом результата. */
public final class GadgetRecipe extends ShapelessRecipe {
    private static final Serializer SERIALIZER = new Serializer();

    static void register(IEventBus bus) {
        var serializers = DeferredRegister.create(Registries.RECIPE_SERIALIZER, Blueprint.ID);
        serializers.register("combine_gadgets", () -> SERIALIZER);
        serializers.register(bus);
    }

    private GadgetRecipe(ShapelessRecipe recipe) {
        // У ванильного ShapelessRecipe результат фиксирован и не зависит от реестров.
        super(recipe.getGroup(), recipe.category(), recipe.getResultItem(null), recipe.getIngredients());
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return SERIALIZER;
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        var result = super.assemble(input, registries);
        if (!(result.getItem() instanceof Blueprint.Gadget gadget)) return result;

        // Верстак пересчитывает предпросмотр многократно. Читаем заряд без извлечения
        // и переносим только FE, чтобы новый предмет не наследовал чужой UUID или выделение.
        long total = 0;
        for (var stack : input.items()) {
            if (!stack.is(Registration.Building_Gadget.get()) && !stack.is(Registration.CopyPaste_Gadget.get())
                    && !stack.is(Registration.Exchanging_Gadget.get()))
                continue;
            var battery = stack.getCapability(Capabilities.EnergyStorage.ITEM);
            if (battery != null)
                total += Math.clamp(battery.getEnergyStored(), 0, battery.getMaxEnergyStored());
        }
        result.set(BG2DataComponents.FORGE_ENERGY, (int) Math.min(total, gadget.getEnergyMax()));
        return result;
    }

    private static final class Serializer implements RecipeSerializer<GadgetRecipe> {
        @Override
        public MapCodec<GadgetRecipe> codec() {
            return SHAPELESS_RECIPE.codec().xmap(GadgetRecipe::new, recipe -> recipe);
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, GadgetRecipe> streamCodec() {
            return SHAPELESS_RECIPE.streamCodec().map(GadgetRecipe::new, recipe -> recipe);
        }
    }
}
