package su.tactics.tsuwrench.mek;

import mekanism.common.item.ItemConfigurator;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public final class MekConfigurator {
    /** Resolve the actual optional API on a disposable stack, including the erased mode getter. */
    public static boolean supports(Item item) {
        if (!(item instanceof ItemConfigurator configurator)) return false;
        ItemConfigurator.ConfiguratorMode mode = configurator.getMode(item.getDefaultInstance());
        return mode != null && ItemConfigurator.ConfiguratorMode.WRENCH != null;
    }

    public static boolean isWrenchMode(ItemStack stack) {
        return stack.getItem() instanceof ItemConfigurator configurator
                && configurator.getMode(stack) == ItemConfigurator.ConfiguratorMode.WRENCH;
    }

    private MekConfigurator() {}
}
