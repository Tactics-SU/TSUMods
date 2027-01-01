package su.tactics.tsuwrench;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.StandingAndWallBlockItem;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.state.BlockState;
import su.tactics.tsuwrench.mixin.StandingAndWallBlockItemAccessor;

/** A registered pair is a claim, not proof: confirm the actual placement item and the current native loot. */
final class PlainDrop {
    static boolean pack(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state,
                        ResourceLocation blockId, ResourceLocation itemId) {
        var block = state.getBlock();
        if (state.hasBlockEntity() || block instanceof EntityBlock || level.getBlockEntity(pos) != null
                || !NativePlainBlock.hasStandardBreakAndLoot(block)
                || !(BuiltInRegistries.ITEM.get(itemId) instanceof BlockItem item) || block.asItem() != item
                || !blockId.getNamespace().equals(itemId.getNamespace())) return false;
        var primary = item.getBlock();
        var primaryId = BuiltInRegistries.BLOCK.getKey(primary);
        if (primaryId == null || !blockId.getNamespace().equals(primaryId.getNamespace()) || primary.asItem() != item
                || primary instanceof EntityBlock || primary.defaultBlockState().hasBlockEntity()) return false;
        if (block != primary && (!(item instanceof StandingAndWallBlockItem)
                || ((StandingAndWallBlockItemAccessor) item).tsuwrench$wallBlock() != block)) return false;
        var expected = new ItemStack(item);
        if (!expected.getComponentsPatch().isEmpty() || !DataComponents.COMMON_ITEM_COMPONENTS.keySet().containsAll(expected.getComponents().keySet())) return false;
        return BreakTransaction.pack(player, level, pos, state, null, () -> {
            if (state.requiresCorrectToolForDrops() && !player.hasCorrectToolForDrops(state)) return ItemStack.EMPTY;
            return PlainLoot.verify(player, level, pos, state, blockId, primaryId, itemId, expected, true);
        });
    }

    private PlainDrop() {}
}
