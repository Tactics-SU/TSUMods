package su.tactics.tsufixes.nc;

import igentuman.nc.handler.fluid.FluidStackHandler;
import su.tactics.tsufixes.nc.ManualFluids.Action;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandlerItem;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

public final class StaticChecks {
    public static void main(String[] args) throws Exception {
        expect(ProcessorRules.FE.size() == 22 && !ProcessorRules.FE.contains("steam_turbine")
                && !ProcessorRules.FE.contains("leacher"), "22 FE machines");
        energy();
        migration();
        targets();
        net.neoforged.fml.loading.LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap(); // registry-only fixture: no loader, client, server, profile or world
        transfers();
        System.out.println("PASS: energy, chemical NBT migration, target ABI, indexed fluid staging");
        FluidGuiChecks.run();
        ScrubberChecks.run();
    }

    private static void energy() {
        AtomicInteger upgrades = new AtomicInteger(2), changes = new AtomicInteger();
        ProcessorEnergy s = new ProcessorEnergy(1000, 77, upgrades::get, changes::incrementAndGet);
        expect(s.getMaxEnergyStored() == 110000, "base + two upgrades");
        s.deserializeNBT(null, LongTag.valueOf(140000));
        expect(s.getEnergyStoredL() == 140000, "legacy long");
        s.setCapacity(1); // NC catalyst refresh must not clamp
        upgrades.set(0);
        expect(s.getMaxEnergyStoredL() == 10000 && s.receiveEnergyL(10000, false) == 0, "overfull refuses FE");
        var saved = s.serializeNBT(null);
        ProcessorEnergy reloaded = new ProcessorEnergy(1000, 77, upgrades::get, changes::incrementAndGet);
        reloaded.deserializeNBT(null, saved);
        expect(reloaded.getEnergyStoredL() == 140000, "overfull save/load is lossless");
        reloaded.drainEnergy(1000);
        expect(reloaded.getEnergyStoredL() == 139000, "overfull drains without clamping");
        reloaded.drainEnergy(130000);
        expect(reloaded.receiveEnergyL(9000, true) == 1000 && reloaded.getEnergyStoredL() == 9000, "receive simulate/rate");
        expect(reloaded.receiveEnergyL(9000, false) == 1000 && reloaded.getEnergyStoredL() == 10000, "receive execute");
        expect(reloaded.extractEnergyL(9000, false) == 77 && reloaded.getEnergyStoredL() == 9923, "extract rate");
        upgrades.set(1);
        expect(reloaded.getMaxEnergyStoredL() == 60000 && changes.get() == 4, "upgrade and dirty callbacks");
    }

    private static void migration() {
        CompoundTag source = new CompoundTag(), content = new CompoundTag(), itemHandler = new CompoundTag();
        source.put("ContentHandler", content);
        content.put("ItemHandler", itemHandler);
        CompoundTag fluid = new CompoundTag();
        fluid.putIntArray("fixture", new int[] {301, 402});
        content.put("FluidHandler", fluid);
        CompoundTag inv = new CompoundTag();
        itemHandler.put("Items", inv);
        inv.putInt("Size", 2);
        ListTag items = new ListTag();
        inv.put("Items", items);
        for (int i = 0; i < 2; i++) {
            CompoundTag stack = new CompoundTag();
            stack.putInt("Slot", i);
            stack.putString("id", "fixture:" + i);
            stack.putInt("count", 3 + i);
            items.add(stack);
        }
        CompoundTag map = new CompoundTag();
        itemHandler.put("SideMap", map);
        for (int i = 0; i < 6; i++) {
            CompoundTag side = new CompoundTag();
            side.putIntArray("pairs", new int[] {i * 100, 501});
            map.put("Side" + i, side);
        }
        CompoundTag migrated = ChemicalSlots.migrate(source);
        var updatedContent = migrated.getCompound("ContentHandler");
        var updated = updatedContent.getCompound("ItemHandler");
        var newInv = updated.getCompound("Items");
        expect(inv.getInt("Size") == 2 && newInv.getInt("Size") == 3, "inventory shape + no source mutation");
        var stacks = newInv.getList("Items", 10);
        expect(stacks.getCompound(0).getInt("Slot") == 1 && stacks.getCompound(1).getInt("Slot") == 2
                && stacks.getCompound(0).getInt("count") == 3 && stacks.getCompound(1).getString("id").equals("fixture:1"), "upgrades preserved");
        for (int i = 0; i < 6; i++) expect(Arrays.equals(updated.getCompound("SideMap").getCompound("Side" + i).getIntArray("pairs"),
                new int[] {100, i * 100 + 1, 502}), "side map " + i);
        expect(updatedContent.getCompound("FluidHandler").equals(fluid), "fluid data untouched");
        expect(ChemicalSlots.migrate(migrated.copy()).equals(migrated), "saving/reloading doesn't migrate twice");
    }

    private static void transfers() {
        FluidStackHandler h = new FluidStackHandler(2, new int[] {8000, 100000});
        h.setFluidInTank(0, water(9000)); // over the new nominal, never truncated
        expect(h.fillTank(0, water(1), net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.SIMULATE) == 0,
                "overfull tank refuses fill");
        h.setFluidInTank(1, water(250));
        var take = ManualFluids.stage(h, 1, new Portable(0, 250), Action.TAKE, false);
        expect(take != null && take.fluid().getAmount() == 250 && h.getFluidInTank(1).getAmount() == 250, "portable extracts 250; plan leaves machine untouched");
        expect(h.getFluidInTank(0).getAmount() == 9000 && ManualFluids.stage(h, 1, new Portable(0, 1000), Action.TAKE_MAX, true) == null,
                "indexed, ordinary bucket rejects 250");
        h.setFluidInTank(1, water(1000));
        expect(ManualFluids.stage(h, 1, new Portable(0, 1000), Action.TAKE, true).fluid().getAmount() == 1000, "bucket 1 B extraction");
        expect(ManualFluids.stage(h, 1, new Portable(1000, 1000), Action.POUR, true).fluid().getAmount() == 1000, "bucket manual output fill");
        h.setFluidInTank(0, new FluidStack(Fluids.LAVA, 500));
        expect(ManualFluids.stage(h, 0, new Portable(1000, 1000), Action.POUR_MAX, true) == null && h.getFluidInTank(0).getAmount() == 500,
                "reject incompatible input");
    }

    private static FluidStack water(int n) { return n <= 0 ? FluidStack.EMPTY : new FluidStack(Fluids.WATER, n); }

    private static final class Portable implements IFluidHandlerItem {
        private int stored;
        private final int cap;
        Portable(int initial, int cap) { stored = initial; this.cap = cap; }
        public ItemStack getContainer() { return new ItemStack(Items.BUCKET); }
        public int getTanks() { return 1; }
        public FluidStack getFluidInTank(int tank) { return water(stored); }
        public int getTankCapacity(int tank) { return cap; }
        public boolean isFluidValid(int tank, FluidStack fluid) { return fluid.getFluid() == Fluids.WATER; }
        public int fill(FluidStack fluid, FluidAction act) {
            if (!isFluidValid(0, fluid)) return 0;
            int moved = Math.min(fluid.getAmount(), cap - stored);
            if (act.execute()) stored += moved;
            return moved;
        }
        public FluidStack drain(FluidStack fluid, FluidAction act) {
            return isFluidValid(0, fluid) ? drain(fluid.getAmount(), act) : FluidStack.EMPTY;
        }
        public FluidStack drain(int amount, FluidAction act) {
            int moved = Math.min(amount, stored);
            if (act.execute()) stored -= moved;
            return water(moved);
        }
    }

    private static void targets() throws IOException {
        expect(calls("igentuman/nc/setup/entries/Processors", "processors", "proc") == 19, "19 registration calls");
        expect(calls("igentuman/nc/setup/entries/Processors", "proc", "forProcessor") == 1, "layout hook");
        expect(calls("igentuman/nc/recipe/RecipeInfo", "tryStartRecipe", "findMaximumParallelism") == 1, "pre-commit gate hook");

    }

    private static int calls(String owner, String method, String callee) throws IOException {
        ClassNode node = new ClassNode();
        try (var in = StaticChecks.class.getResourceAsStream('/' + owner + ".class")) {
            if (in == null) throw new IOException("Missing " + owner);
            new ClassReader(in).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        int result = 0;
        for (var m : node.methods) if (m.name.equals(method))
            for (var insn : m.instructions) if (insn instanceof MethodInsnNode call && call.name.equals(callee)) ++result;
        return result;
    }

    private static void expect(boolean ok, String name) { if (!ok) throw new AssertionError(name); }
}
