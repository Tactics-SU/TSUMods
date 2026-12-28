package dk.blueprint.mixin;

import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.direwolf20.buildinggadgets2.util.datatypes.TagPos;
import dk.blueprint.RailPlan;
import java.util.ArrayList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = StatePos.class, remap = false)
abstract class RailRotationMixin {
    @Inject(method = "rotate90Degrees", at = @At("RETURN"), cancellable = true)
    private static void rotateRails(ArrayList<StatePos> cells, ArrayList<TagPos> entities,
            CallbackInfoReturnable<ArrayList<StatePos>> ci) {
        dk.blueprint.DecorData.rotate(cells, ci.getReturnValue());
        dk.blueprint.LootCell.rotate(cells, ci.getReturnValue());
        dk.blueprint.FillCell.rotate(cells, ci.getReturnValue());
        if (cells instanceof RailPlan)
            ci.setReturnValue(RailPlan.rotate(cells, ci.getReturnValue()));
    }
}
