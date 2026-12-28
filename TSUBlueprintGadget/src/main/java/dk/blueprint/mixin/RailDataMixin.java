package dk.blueprint.mixin;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import dk.blueprint.RailPlan;
import java.util.ArrayList;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = BG2Data.class, remap = false)
abstract class RailDataMixin {
    @Inject(method = "statePosListToNBTMapArray", at = @At("RETURN"))
    private static void writeRails(ArrayList<StatePos> cells, CallbackInfoReturnable<CompoundTag> ci) {
        dk.blueprint.LootCell.save(cells, ci.getReturnValue());
        dk.blueprint.DecorData.save(cells, ci.getReturnValue());
        RailPlan.save(cells, ci.getReturnValue());
        dk.blueprint.FillCell.save(cells, ci.getReturnValue());
    }

    @Inject(method = "statePosListFromNBTMapArray", at = @At("RETURN"), cancellable = true)
    private static void readRails(CompoundTag tag, CallbackInfoReturnable<ArrayList<StatePos>> ci) {
        if (tag == null || ci.getReturnValue() == null) return;
        dk.blueprint.DecorData.load(tag, ci.getReturnValue());
        dk.blueprint.LootCell.load(tag, ci.getReturnValue());
        dk.blueprint.FillCell.load(tag, ci.getReturnValue());
        ci.setReturnValue(RailPlan.load(tag, ci.getReturnValue()));
    }
}
