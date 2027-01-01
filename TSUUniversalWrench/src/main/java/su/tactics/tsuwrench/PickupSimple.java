package su.tactics.tsuwrench;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;

/** A data-only opt-in for inert blocks, not a way to inherit the built-in adapter allowlist. */
final class PickupSimple implements BlockAdapters.Adapter {
    static final TagKey<Block> TAG = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(TsuWrench.ID, "pickup_simple"));

    @Override public boolean industrial() { return true; } // claim the gesture even on a bad tag entry (including MI)
    @Override public boolean matches(Level level, BlockPos pos) { return level.getBlockState(pos).is(TAG); }

    @Override public boolean dismantle(ServerPlayer player, BlockPos pos) {
        var level = player.serverLevel();
        var state = level.getBlockState(pos);
        var block = state.getBlock();
        var id = BuiltInRegistries.BLOCK.getKey(block);
        if (!state.is(TAG) || state.isAir() || state.hasBlockEntity() || block instanceof EntityBlock
                || level.getBlockEntity(pos) != null || !state.getValues().isEmpty() || !state.getFluidState().isEmpty()
                // A propertyless marker may be a subclass with native positional cleanup; opt-in is not a sandbox.
                || !NativePlainBlock.hasStandardBreakAndLoot(block)
                || state.getDestroySpeed(level, pos) < 0 || !player.canInteractWithBlock(pos, 0.0)
                || !(block.asItem() instanceof BlockItem item) || item.getBlock() != block
                || !id.equals(BuiltInRegistries.ITEM.getKey(item))) return false;
        var expected = new ItemStack(item);
        if (expected.has(DataComponents.BLOCK_ENTITY_DATA) || expected.has(DataComponents.BLOCK_STATE)) return false;
        return BreakTransaction.pack(player, level, pos, state, null,
                () -> PlainLoot.verify(player, level, pos, state, id, id, id, expected, false));
    }
}
