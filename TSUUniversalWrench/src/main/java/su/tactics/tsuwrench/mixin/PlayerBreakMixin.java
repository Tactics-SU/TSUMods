package su.tactics.tsuwrench.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import su.tactics.tsuwrench.BreakTransaction;

@Mixin(ServerPlayerGameMode.class)
abstract class PlayerBreakMixin {
    @Shadow protected ServerLevel level;

    @WrapMethod(method = "destroyBlock", require = 1, allow = 1)
    private boolean tsuwrench$oneBreak(BlockPos pos, Operation<Boolean> original) {
        return BreakTransaction.runNativeBreak((ServerPlayerGameMode) (Object) this, level, pos, () -> original.call(pos));
    }

    @WrapOperation(method = "destroyBlock", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/level/block/Block;playerWillDestroy(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/entity/player/Player;)Lnet/minecraft/world/level/block/state/BlockState;"), require = 1, allow = 1)
    private BlockState tsuwrench$noMiningFx(Block block, Level level, BlockPos pos, BlockState state, Player player, Operation<BlockState> original) {
        // The allowlisted blocks inherit the method that emits mining FX/game events and returns the state.
        return BreakTransaction.match((ServerPlayerGameMode) (Object) this, pos) == null
                ? original.call(block, level, pos, state, player) : state;
    }

    @WrapOperation(method = "destroyBlock", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/item/ItemStack;mineBlock(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;)V"), require = 1, allow = 1)
    private void tsuwrench$noToolDamage(ItemStack tool, Level level, BlockState state, BlockPos pos, Player player, Operation<Void> original) {
        if (BreakTransaction.match((ServerPlayerGameMode) (Object) this, pos) == null) original.call(tool, level, state, pos, player);
    }

    @WrapOperation(method = "destroyBlock", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/server/level/ServerPlayerGameMode;removeBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Z"), require = 2, allow = 2)
    private boolean tsuwrench$remove(ServerPlayerGameMode mode, BlockPos pos, BlockState state, boolean harvest, Operation<Boolean> original) {
        var attempt = BreakTransaction.match(mode, pos);
        if (attempt == null) return original.call(mode, pos, state, harvest);
        if (!attempt.capture(state)) return false;
        boolean removed = false;
        try {
            removed = original.call(mode, pos, state, harvest);
            return removed;
        } finally {
            attempt.finish(removed);
        }
    }

    @WrapOperation(method = "destroyBlock", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/level/block/Block;playerDestroy(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/world/item/ItemStack;)V"), require = 1, allow = 1)
    private void tsuwrench$loot(Block block, Level level, Player player, BlockPos pos, BlockState state,
                                   BlockEntity removed, ItemStack tool, Operation<Void> original) {
        var attempt = BreakTransaction.match((ServerPlayerGameMode) (Object) this, pos);
        if (attempt == null || !attempt.replacesLoot(state, removed)) original.call(block, level, player, pos, state, removed, tool);
    }
}
