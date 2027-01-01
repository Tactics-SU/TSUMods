package su.tactics.tsuwrench;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.neoforged.neoforge.common.extensions.IBlockExtension;

/** .262 uses named methods. Allow a positional onRemove, not an unknown extra loot or player-break path. */
final class NativePlainBlock {
    private static final ClassValue<Boolean> STANDARD = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            try {
                if (type.getMethod("onDestroyedByPlayer", BlockState.class, Level.class, BlockPos.class,
                            Player.class, boolean.class, FluidState.class).getDeclaringClass() != IBlockExtension.class
                        || type.getMethod("playerWillDestroy", Level.class, BlockPos.class, BlockState.class,
                            Player.class).getDeclaringClass() != Block.class
                        || type.getMethod("playerDestroy", Level.class, Player.class, BlockPos.class, BlockState.class,
                            BlockEntity.class, ItemStack.class).getDeclaringClass() != Block.class) return false;
                for (var c = type; c != null; c = c.getSuperclass()) {
                    try {
                        return c.getDeclaredMethod("getDrops", BlockState.class, LootParams.Builder.class)
                                .getDeclaringClass() == BlockBehaviour.class;
                    } catch (NoSuchMethodException inherited) { /* continue up the Java hierarchy */ }
                }
            } catch (NoSuchMethodException | SecurityException unavailable) { /* fail closed */ }
            return false;
        }
    };

    static boolean hasStandardBreakAndLoot(Block block) { return STANDARD.get(block.getClass()); }
    private NativePlainBlock() {}
}
