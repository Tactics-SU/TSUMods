package su.tactics.tsufixes.mixin.nc;

import igentuman.nc.block_entity.GasScrubberBE;
import igentuman.nc.block_entity.GlobalBlockEntity;
import igentuman.nc.recipe.RecipeInfo;
import igentuman.nc.recipe.UniversalProcessorRecipe;
import igentuman.nr.radiation.storage.NRAttachments;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import su.tactics.tsufixes.nc.ProcessorRules;

@Mixin(value = RecipeInfo.class, remap = false)
abstract class BoraxCycleMixin {
    @Shadow @Final public GlobalBlockEntity be;
    @Shadow public Recipe<?> recipe;
    @Shadow public Recipe<?> lastRecipe;
    @Shadow public boolean active, stuck;
    @Shadow public abstract java.util.HashMap<String, Recipe<?>> getRecipes();
    @Shadow private int findMaximumParallelism(UniversalProcessorRecipe recipe, int requested) { throw new AssertionError(); }
    @Shadow private Recipe<?> getRecipeFromTag(String id) { throw new AssertionError(); }
    @Unique private boolean tsufixes$awaitingRecipe;

    // NC moved the call from the one-argument method to the two-argument overload.
    @Redirect(method = {
            "tryStartRecipe(Lnet/minecraft/world/item/crafting/Recipe;)Z",
            "tryStartRecipe(Lnet/minecraft/world/item/crafting/Recipe;I)Z"
    }, at = @At(value = "INVOKE", target =
            "Ligentuman/nc/recipe/RecipeInfo;findMaximumParallelism(Ligentuman/nc/recipe/UniversalProcessorRecipe;I)I"),
            require = 1, allow = 1)
    private int tsufixes$canStart(RecipeInfo self, UniversalProcessorRecipe candidate, int requested) {
        int batch = findMaximumParallelism(candidate, requested);
        if (batch == 0 || !(be instanceof GasScrubberBE)
                || candidate != getRecipes().get(ProcessorRules.BORAX_RECIPE)) return batch;
        if (!(be.getLevel() instanceof ServerLevel level)) return 0;
        ChunkPos center = new ChunkPos(be.getBlockPos());
        // Same loaded work area as GasScrubberBE.clearAirContamination. No chunk loads or attachment creation.
        for (int dx = -4; dx <= 4; ++dx) {
            for (int dz = -4; dz <= 4; ++dz) {
                var chunk = level.getChunkSource().getChunkNow(center.x + dx, center.z + dz);
                if (chunk != null && chunk.getExistingData(NRAttachments.CHUNK_RADIATION.get())
                        .filter(data -> data.air().totalActivityBq() > 0).isPresent()) return batch;
            }
        }
        return 0;
    }

    @Inject(method = "load", at = @At("RETURN"))
    private void tsufixes$rememberReservedCycle(Tag nbt, CallbackInfo ci) {
        if (be instanceof GasScrubberBE) {
            tsufixes$awaitingRecipe = nbt instanceof CompoundTag tag
                    && ProcessorRules.BORAX_RECIPE.equals(tag.getString("recipe"))
                    && (stuck ? lastRecipe == null : recipe == null);
        }
    }

    @Inject(method = "resetCatalystModifiers", at = @At("HEAD"))
    private void tsufixes$restoreBeforeEnergyCalculation(CallbackInfo ci) {
        if (!tsufixes$awaitingRecipe) return;
        Recipe<?> restored = getRecipeFromTag(ProcessorRules.BORAX_RECIPE);
        if (restored instanceof UniversalProcessorRecipe) {
            if (stuck) lastRecipe = restored;
            else recipe = restored;
            tsufixes$awaitingRecipe = false;
        }
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void tsufixes$protectUnresolvedReservation(CallbackInfo ci) {
        if (tsufixes$awaitingRecipe) {
            active = false;
            ci.cancel(); // Do not discard a reservation if its recipe is temporarily unavailable.
        }
    }

    @Inject(method = "save", at = @At("RETURN"))
    private void tsufixes$saveReservation(CallbackInfoReturnable<Tag> cir) {
        if (tsufixes$awaitingRecipe && cir.getReturnValue() instanceof CompoundTag tag) {
            tag.putString("recipe", ProcessorRules.BORAX_RECIPE);
        }
    }
}
