package su.tactics.engineering.api;

import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/** Implement on a server BlockEntity. The inlet owns and persists its inventory. */
public interface MachineController {
    FixedLayout layout();
    boolean accepts(Container inlet,int slot,ItemStack stack);
}
