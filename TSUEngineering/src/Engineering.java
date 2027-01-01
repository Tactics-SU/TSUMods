package su.tactics.engineering.api;

import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import java.util.List;
import java.util.function.Function;
import su.tactics.multiblocks.api.Features;
import su.tactics.multiblocks.api.Multiblocks.Entry;
import su.tactics.engineering.FixedPattern;
import su.tactics.engineering.Machines;
import su.tactics.multiblocks.api.Blueprint;

public final class Engineering {
    private Engineering() {}
    /**
     * Resolve the shape used on the server. Register the returned plan once on both sides
     * during common setup; one ID per controller, module, origin and input limit. Runtime rotation,
     * speed and load are not part of this key. This method does not register a client entry.
     */
    public static Blueprint blueprint(ResourceLocation id, Block controller, FixedLayout layout) {
        return FixedPattern.create(id,controller,layout);
    }

    /** Opt in per volume design during common setup on BOTH sides. This registers the entry
     * AND profile. The first allowed block must be layout.module(); it is the example only. */
    public static Blueprint registerModular(ResourceLocation id, Block controller, FixedLayout layout,
            List<Block> allowed, Function<Blueprint,Entry> entry, Features.Profile profile) {
        return FixedPattern.registerModular(id,controller,layout,allowed,entry,profile);
    }

    /** Server thread, no binding, stress request or advancement. Not authority for a later tick. */
    public static <T extends BlockEntity & MachineController> ModuleSnapshot modules(T controller) {
        return Machines.modules(controller);
    }

    /** Use instead of tick, not in addition. Same units and cadence, plus the priced configuration. */
    public static <T extends BlockEntity & MachineController> ModuleOperation operate(T controller, boolean demand) {
        return Machines.operate(controller,demand);
    }

    /** Borrow during this server tick only; never cache across callbacks or rebuilds. */
    public static <T extends BlockEntity & MachineController> net.minecraft.world.Container input(T controller) {
        return Machines.input(controller);
    }

    /** BOTH, common setup. Register the returned instance via Features.register with
     * one section count rule (1..8) before inspection; one ID per terminal/section/origin. */
    public static Blueprint centerBlueprint(ResourceLocation id, Block terminal, CenterLayout layout) {
        return Machines.centerBlueprint(id,terminal,layout);
    }

    /** Server thread. Read only; never authorizes service. */
    public static PowerSnapshot power(BlockEntity terminal) { return Machines.power(terminal); }

    /** Server thread. Positive FE for the entire current tick; skip when idle.
     * Same live pair and price replay the first result. Only PAID authorizes service. */
    public static PowerPayment pay(BlockEntity terminal, int amountFE) { return Machines.pay(terminal,amountFE); }

    /** Read-only on the server thread. Recheck ownership and identity before use.
     * PARTIAL does not prove disconnection; LIMIT returns no peers. */
    public static DataNetwork network(BlockEntity controller) {
        return Machines.network(controller);
    }

    /** Once per server tick, including idle ticks. Never consumes input. */
    public static <T extends BlockEntity & MachineController> WorkResult tick(T controller, boolean demand) {
        return Machines.run(controller, demand);
    }
}
