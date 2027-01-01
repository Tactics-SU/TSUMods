package su.tactics.tsuwrench;

import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

public final class FallbackDrop {
    static final String MARKER = "tsuwrench:packed_fallback";

    public static boolean isMarked(ItemEntity entity) {
        return entity.getPersistentData().getBoolean(MARKER);
    }

    /** Use only at the vanilla pickup's insertion site, after the pickup event and vanilla eligibility. */
    public static boolean insertPickup(Inventory inventory, ItemStack one) {
        if (!Delivery.insertOne(inventory, one)) return false;
        // Vanilla publishes pickup and removes the now-empty item entity.
        one.setCount(0);
        return true;
    }

    private FallbackDrop() {}
}
