package su.tactics.tsuwrench.mi;

import aztech.modern_industrialization.machines.blockentities.multiblocks.ElectricBlastFurnaceBlockEntity;
import aztech.modern_industrialization.machines.blockentities.multiblocks.ElectricCraftingMultiblockBlockEntity;
import aztech.modern_industrialization.machines.blockentities.multiblocks.GeneratorMultiblockBlockEntity;
import aztech.modern_industrialization.machines.multiblocks.HatchBlockEntity;
import aztech.modern_industrialization.machines.multiblocks.MultiblockMachineBlockEntity;
import aztech.modern_industrialization.machines.multiblocks.ShapeMatcher;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;

/** An unformed controller can still hold references, even after HatchBlockEntity.unlink(). */
public final class HatchReferences {
    // Values contain only positions, not BE/level references. Nothing is written to an item, chunk, or world.
    // Key by controller instance so an unloaded/reloaded hatch at that position is not falsely considered safe.
    private static final WeakHashMap<MultiblockMachineBlockEntity, Set<BlockPos>> MATCHES = new WeakHashMap<>();

    public static synchronized void afterRematch(MultiblockMachineBlockEntity controller, ShapeMatcher matcher) {
        if (controller.getLevel().isClientSide() || !matcher.isMatchSuccessful()) return;
        Class<?> type = controller.getClass();
        // These audited native callbacks rebuild all their item/fluid/energy reference lists on a successful match.
        boolean replaces = type == ElectricBlastFurnaceBlockEntity.class || type == ElectricCraftingMultiblockBlockEntity.class
                || type == GeneratorMultiblockBlockEntity.class;
        var positions = replaces ? new HashSet<BlockPos>() : MATCHES.getOrDefault(controller, new HashSet<>());
        for (var hatch : matcher.getMatchedHatches()) positions.add(hatch.getBlockPos().immutable());
        if (positions.isEmpty()) MATCHES.remove(controller);
        else MATCHES.put(controller, positions);
    }

    public static synchronized boolean busy(HatchBlockEntity hatch) {
        if (hatch.isMatched()) return true;
        for (var entry : MATCHES.entrySet()) {
            var controller = entry.getKey();
            if (controller != null && !controller.isRemoved() && controller.getLevel() == hatch.getLevel()
                    && entry.getValue().contains(hatch.getBlockPos())) return true;
        }
        return false;
    }

    private HatchReferences() {}
}
