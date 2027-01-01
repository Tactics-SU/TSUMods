package su.tactics.tsuwrench.mi;

import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/** A cancelled native placement keeps the item; MI must not spill its provisional BE on rollback. */
public final class IndustrialPlacement {
    private static final ThreadLocal<Placement> ACTIVE = new ThreadLocal<>();
    private static final class Placement {
        final ItemStack stack;
        BlockEntity provisional;
        Placement(ItemStack stack) { this.stack = stack; }
    }

    public static InteractionResult place(UseOnContext context, Supplier<InteractionResult> original) {
        var stack = context.getItemInHand();
        if (context.getLevel().isClientSide() || !IndustrialMachineAdapter.packed(stack)) return original.get();
        if (ACTIVE.get() != null) return InteractionResult.FAIL;
        var attempt = new Placement(stack);
        ACTIVE.set(attempt);
        try {
            var result = original.get();
            // CommonHooks has committed the place event; game modes restore creative count, not components.
            var player = context.getPlayer();
            var placed = attempt.provisional;
            if (result.consumesAction() && placed != null && !placed.isRemoved()
                    && context.getLevel().getBlockEntity(placed.getBlockPos()) == placed
                    && player != null && player.getAbilities().instabuild) {
                stack.remove(DataComponents.BLOCK_ENTITY_DATA);
                stack.set(DataComponents.MAX_STACK_SIZE, stack.getPrototype().get(DataComponents.MAX_STACK_SIZE));
            }
            return result;
        } finally {
            ACTIVE.remove();
        }
    }

    public static boolean preserveOrientation(BlockEntity be, ItemStack stack) {
        if (!IndustrialMachineAdapter.preserveOrientation(be, stack)) return false;
        var attempt = ACTIVE.get();
        if (attempt != null && attempt.stack == stack) attempt.provisional = be;
        return true;
    }

    public static boolean suppressProvisional(Level level, BlockPos pos, BlockEntity be) {
        var attempt = ACTIVE.get();
        return be != null && attempt != null && attempt.provisional == be && be.getLevel() == level
                && be.getBlockPos().equals(pos);
    }

    private IndustrialPlacement() {}
}
