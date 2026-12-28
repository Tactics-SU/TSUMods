package su.tactics.tsubiters.breach.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import su.tactics.tsubiters.breach.StructureTracking;

@Mixin(value = CommonHooks.class, remap = false)
public abstract class StructurePlacementMixin {
    @Inject(method = "onPlaceItemIntoWorld", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/level/block/state/BlockState;onPlace(Lnet/minecraft/world/level/Level;"
                    + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)V"), require = 1)
    private static void tsubiters$placed(UseOnContext context, CallbackInfoReturnable<InteractionResult> callback,
                                         @Local Item item, @Local List<BlockSnapshot> snapshots) {
        // This call site is after cancellation / rollback branching. The pre-use Item local also covers a spent stack.
        if (snapshots.size() == 1 && context.getLevel() instanceof ServerLevel level
                && context.getPlayer() instanceof ServerPlayer player) {
            StructureTracking.placed(level, player, item, snapshots.getFirst());
        }
    }
}
