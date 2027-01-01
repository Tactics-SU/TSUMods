package su.tactics.tsufixes.nc;

import igentuman.nc.handler.fluid.FluidStackHandler;
import igentuman.nc.util.SlotDef;
import igentuman.nc.util.SlotsLayout;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.Supplier;
import mekanism.common.attachments.containers.fluid.AttachedFluids;
import mekanism.common.item.ItemGaugeDropper;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.WaterFluid;
import net.neoforged.neoforge.common.SoundActions;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import su.tactics.tsufixes.nc.ManualFluids.Action;

final class FluidGuiChecks {
    static void run() throws ReflectiveOperationException {
        for (int i = 0; i < 128; i++) for (Action a : Action.values()) {
            int id = ManualFluids.button(i, a);
            expect(ManualFluids.isButton(id) && ManualFluids.action(id) == a && ManualFluids.tank(id) == i, "codec");
            expect(!ManualFluids.isButton(id | 128), "reserved bit");
        }
        for (int id = 0x54534600; id < 0x54534800; id++) expect(!ManualFluids.isButton(id), "old protocol");
        expect(ManualFluids.actionForClick(new ItemStack(Items.BUCKET), 0, true, true) == null, "only dropper can discard");
        var dropper = new ItemStack(register(BuiltInRegistries.ITEM, "mekanism:gauge_dropper",
                () -> new ItemGaugeDropper(new Item.Properties())));
        discard(dropper);
        sounds();
        System.out.println("PASS: indexed menu gestures/clear, real Mek item fixture, refusal and one post-commit sound dispatch");
    }

    private static void discard(ItemStack dropper) {
        // Real Mek payload type, attached in an isolated registry fixture without a mod loader.
        var attachment = DataComponentType.<AttachedFluids>builder().persistent(AttachedFluids.CODEC).build();
        dropper.set(attachment, new AttachedFluids(List.of(new FluidStack(Fluids.WATER, 321))));
        var snapshot = dropper.copy();
        var bucket = new ItemStack(Items.WATER_BUCKET);
        bucket.set(DataComponents.CUSTOM_NAME, Component.literal("Gauge Dropper"));
        expect(ManualFluids.actionForClick(bucket, 0, true, true) == null, "renamed non-dropper cannot discard");
        expect(ManualFluids.actionForClick(dropper, 1, true, true) == null && ManualFluids.actionForClick(dropper, 2, true, false) == null
                && ManualFluids.actionForClick(ItemStack.EMPTY, 0, true, false) == null
                && ManualFluids.actionForClick(dropper, 0, false, true) == null, "wrong gesture or empty cursor");
        for (var item : List.of(bucket, dropper)) {
            expect(ManualFluids.actionForClick(item, 0, false, false) == Action.TAKE
                    && ManualFluids.actionForClick(item, 1, false, false) == Action.POUR
                    && ManualFluids.actionForClick(item, 0, true, false) == Action.TAKE_MAX
                    && ManualFluids.actionForClick(item, 1, true, false) == Action.POUR_MAX, "four transfer gestures");
        }

        var layout = SlotsLayout.create();
        for (int i = 0; i < 5; i++) layout.slots.add(new SlotDef(i * 20, 0));
        var slots = new ManualFluids.TankLayout(layout, 2, 1, 1, 1);
        expect(slots.tankAt(0, 0) == -1 && slots.tankAt(60, 0) == -1 && slots.tankAt(36, 0) == -1,
                "item slots and space between gauges are not tank targets");
        int input = slots.tankAt(40, 4), output = slots.tankAt(95, 4);
        expect(input == 1 && output == 2, "selected input and output map to the renderer's tank indices");
        expect(ManualFluids.action(ManualFluids.button(input, Action.TAKE)) == Action.TAKE
                && ManualFluids.action(ManualFluids.button(output, Action.POUR)) == Action.POUR,
                "transfer button kinds");
        var clear = ManualFluids.actionForClick(dropper, 0, true, true);
        expect(clear == Action.CLEAR && !ManualFluids.isButton(70), "ctrl-shift-left selects a distinct action");
        int button = ManualFluids.button(output, clear);
        expect(ManualFluids.action(button) == clear && ManualFluids.tank(button) == output
                && ManualFluids.action(button | 128) == null, "clear button round trip, reject reserved bit");

        var tanks = new FluidStackHandler(3, 8000);
        for (int i = 0; i < tanks.getTanks(); i++) tanks.setFluidInTank(i, new FluidStack(Fluids.WATER, 9000));
        var sided = tanks.createExternalView(new int[]{0}, new int[]{2});
        expect(!ManualFluids.clear(tanks, input, dropper, () -> false) && tanks.getFluidInTank(input).getAmount() == 9000,
                "authorization refusal before mutation");
        expect(!ManualFluids.clear(tanks, input, bucket, () -> true)
                && !ManualFluids.clear(tanks, input, dropper.copyWithCount(2), () -> true)
                && !ManualFluids.clear(tanks, 3, dropper, () -> true)
                && !ManualFluids.clear(tanks, -1, dropper, () -> true), "reject ordinary item, invalid stack and invalid index");
        expect(ManualFluids.clear(tanks, input, dropper, () -> true) && tanks.getFluidInTank(input).isEmpty()
                && tanks.getFluidInTank(0).getAmount() == 9000 && tanks.getFluidInTank(output).getAmount() == 9000,
                "clear only selected over-capacity input; identical tanks unchanged");
        expect(!ManualFluids.clear(tanks, input, dropper, () -> true), "empty/repeated clear is a no-op");
        expect(ManualFluids.clear(tanks, output, dropper, () -> true) && tanks.getFluidInTank(output).isEmpty()
                && tanks.getFluidInTank(0).getAmount() == 9000
                && sided.drain(1000, FluidAction.SIMULATE).isEmpty(), "output clear preserves sided view behavior");
        expect(ItemStack.matches(snapshot, dropper) && dropper.get(attachment).containers().getFirst().getAmount() == 321,
                "dropper and contents unchanged");
    }

    private static void sounds() throws ReflectiveOperationException {
        var customType = new FluidType(FluidType.Properties.create()
                .sound(SoundActions.BUCKET_EMPTY, SoundEvents.BUCKET_EMPTY_LAVA)
                .sound(SoundActions.BUCKET_FILL, SoundEvents.BUCKET_FILL_LAVA));
        Fluid custom = register(BuiltInRegistries.FLUID, "fixture:custom_sound", () -> new WaterFluid.Source() {
            @Override public FluidType getFluidType() { return customType; }
        });
        var silentType = new FluidType(FluidType.Properties.create());
        Fluid silent = register(BuiltInRegistries.FLUID, "fixture:missing_sound", () -> new WaterFluid.Source() {
            @Override public FluidType getFluidType() { return silentType; }
        });
        var tanks = new FluidStackHandler(2, 8000);
        var events = new ArrayList<>();
        var fluid = new FluidStack(custom, 250);
        var container = new ItemStack(Items.BUCKET);
        var pour = new ManualFluids.Plan(fluid, container, true);
        var take = new ManualFluids.Plan(fluid, container, false);
        var publish = (Runnable) () -> events.add("commit");
        expect(tanks.fillTank(1, fluid, FluidAction.SIMULATE) == 250 && tanks.getFluidInTank(1).isEmpty()
                && events.isEmpty(), "simulation is silent");
        tanks.setFluidInTank(0, new FluidStack(silent, 8000));
        expect(!ManualFluids.commitTransfer(tanks, 0, pour, publish, events::add) && events.isEmpty(), "fill refusal is silent");
        expect(!ManualFluids.commitTransfer(tanks, 1, take, publish, events::add) && events.isEmpty(), "dry take is silent");
        expect(ManualFluids.commitTransfer(tanks, 1, pour, () -> {
            expect(tanks.getFluidInTank(1).getAmount() == 250, "tank commits before publishing");
            publish.run();
        }, events::add) && events.equals(List.of("commit", SoundEvents.BUCKET_EMPTY_LAVA)), "one custom EMPTY after publish");
        events.clear();
        expect(ManualFluids.commitTransfer(tanks, 1, take, publish, events::add)
                && tanks.getFluidInTank(1).isEmpty()
                && events.equals(List.of("commit", SoundEvents.BUCKET_FILL_LAVA)), "one custom FILL after publish");
        events.clear();
        expect(ManualFluids.commitTransfer(tanks, 0, new ManualFluids.Plan(new FluidStack(silent, 200), container, false),
                publish, events::add) && events.equals(List.of("commit", SoundEvents.BUCKET_FILL)), "FILL fallback");
        events.clear();
        expect(ManualFluids.commitTransfer(tanks, 0, new ManualFluids.Plan(new FluidStack(silent, 200), container, true),
                publish, events::add) && events.equals(List.of("commit", SoundEvents.BUCKET_EMPTY)), "EMPTY fallback");
        events.clear();
        // EXECUTE only partially drains; the original NC tank state must be restored before item or sound publication.
        tanks.setFluidInTank(1, new FluidStack(custom, 100));
        expect(!ManualFluids.commitTransfer(tanks, 1, take, publish, events::add)
                && tanks.getFluidInTank(1).getAmount() == 100 && events.isEmpty(), "short EXECUTE rolls back, no publication");
    }

    static <T> T register(Registry<T> registry, String key, Supplier<? extends T> factory) throws ReflectiveOperationException {
        // In this VM only, add the fixture entries that a running loader would otherwise register before freeze.
        var intrusive = MappedRegistry.class.getDeclaredField("unregisteredIntrusiveHolders");
        intrusive.setAccessible(true);
        ((MappedRegistry<?>) registry).unfreeze();
        if (registry == BuiltInRegistries.ITEM || registry == BuiltInRegistries.BLOCK || registry == BuiltInRegistries.FLUID) {
            intrusive.set(registry, new IdentityHashMap<>());
        }
        var entry = Registry.register(registry, ResourceLocation.parse(key), factory.get());
        registry.freeze();
        return entry;
    }

    private static void expect(boolean ok, String name) { if (!ok) throw new AssertionError(name); }
    private FluidGuiChecks() {}
}
