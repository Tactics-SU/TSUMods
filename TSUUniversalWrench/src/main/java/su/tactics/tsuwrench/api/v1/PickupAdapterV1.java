package su.tactics.tsuwrench.api.v1;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

@FunctionalInterface
public interface PickupAdapterV1 {
    /**
     * Server thread, after the native break permission checks, before removal. Read only: check any
     * owner-specific permissions, then return EMPTY to decline or one freshly built, same-ID BlockItem.
     * Only CUSTOM_DATA may differ from the item's defaults. Never mutate the world, player, BE, network,
     * inventory or live stacks, retain this context, drop anything or perform removal yourself.
     * The owner implements/validates restoration in its ordinary placement path, including placement rights.
     */
    ItemStack prepare(Context context);

    /** blockEntity is null if the target has no block entity. */
    record Context(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state, BlockEntity blockEntity) {}
}
