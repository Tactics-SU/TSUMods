package su.tactics.tsufixes.nc;

import igentuman.nc.block_entity.GasScrubberBE;
import igentuman.nc.container.UniversalProcessorContainer;
import igentuman.nc.setup.ModEntries;
import igentuman.nc.setup.Registers;
import igentuman.nc.setup.entries.Processors;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import mekanism.common.attachments.containers.fluid.AttachedFluids;
import mekanism.common.attachments.containers.fluid.ComponentBackedFluidHandler;
import mekanism.common.registration.DoubleDeferredRegister;
import mekanism.common.registration.impl.ItemRegistryObject;
import mekanism.common.registries.MekanismBlocks;
import mekanism.common.registries.MekanismItems;
import mekanism.common.registries.MekanismDataComponents;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.wrappers.FluidBucketWrapper;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import su.tactics.tsufixes.nc.ManualFluids.Action;

/** Registry-only fixture using the pinned processor definition, menu, handler and recipient. No game/world. */
final class ScrubberChecks {
    private static final String ID = "nuclearcraft:gas_scrubber";
    private static final String BASIC = "mekanism:basic_fluid_tank";
    private static final String CREATIVE = "mekanism:creative_fluid_tank";

    static void run() throws ReflectiveOperationException {
        var gasScrubber = Processors.class.getDeclaredMethod("gasScrubber");
        gasScrubber.setAccessible(true);
        gasScrubber.invoke(null);
        var entry = ModEntries.get("gas_scrubber");
        expect(entry.menu().getId().toString().equals(ID), "NC menu ID");
        var block = register(BuiltInRegistries.BLOCK, Registers.BLOCKS, ID);
        register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Registers.BLOCK_ENTITIES, ID);
        register(BuiltInRegistries.MENU, Registers.CONTAINERS, ID);
        var be = new GasScrubberBE(BlockPos.ZERO, block.defaultBlockState(), entry.name());
        var inventory = new Inventory(null);
        var menu = be.createMenu(37, inventory, null);
        expect(menu.getClass() == UniversalProcessorContainer.class && menu.getType() == entry.menu().get(), "NC menu factory");
        var processor = (UniversalProcessorContainer) menu;
        screen(inventory, processor);
        expect(ManualFluids.tankAt(processor, 30, 30) == 0 && ManualFluids.tankAt(processor, 45.99, 45.99) == 0
                && ManualFluids.tankAt(processor, 115, 30) == 1 && ManualFluids.tankAt(processor, 130.99, 45.99) == 1
                && ManualFluids.tankAt(processor, 29.99, 30) == -1 && ManualFluids.tankAt(processor, 46, 30) == -1
                && ManualFluids.tankAt(processor, 131, 30) == -1 && ManualFluids.tankAt(processor, 115, 46) == -1,
                "real 16x16 scrubber hitboxes, left=0, right=1");
        for (var holder : List.of(MekanismDataComponents.ATTACHED_FLUIDS, MekanismDataComponents.ATTACHED_CHEMICALS, MekanismDataComponents.BUCKET_MODE,
                MekanismDataComponents.EDIT_MODE, MekanismDataComponents.SECURITY)) {
            register(BuiltInRegistries.DATA_COMPONENT_TYPE, MekanismDataComponents.DATA_COMPONENTS, holder.getId().toString());
        }
        var tankItem = mekanismTank(BASIC, MekanismBlocks.BASIC_FLUID_TANK.getItemHolder());
        var creativeItem = mekanismTank(CREATIVE, MekanismBlocks.CREATIVE_FLUID_TANK.getItemHolder());
        vanillaFluidTypes();
        // Gear capabilities require a loaded config. Use the real schema's defaults in memory.
        var spec = mekanism.common.config.MekanismConfig.gear.getConfigSpec();
        var values = com.electronwill.nightconfig.core.CommentedConfig.inMemory();
        spec.correct(values);
        var config = Class.forName("net.neoforged.fml.config.LoadedConfig").getDeclaredConstructor(
                com.electronwill.nightconfig.core.CommentedConfig.class, java.nio.file.Path.class, net.neoforged.fml.config.ModConfig.class);
        config.setAccessible(true);
        spec.acceptConfig((net.neoforged.fml.config.IConfigSpec.ILoadedConfig) config.newInstance(values, null, null));
        attachContainers(MekanismItems.GAUGE_DROPPER);
        var dropper = new ItemStack(MekanismItems.GAUGE_DROPPER.get());
        var source = new igentuman.nc.handler.fluid.FluidStackHandler(1, 8000);
        source.setFluidInTank(0, new FluidStack(Fluids.WATER, 3750));
        var oneDose = ManualFluids.stage(source, 0, dropper.copy().getCapability(Capabilities.FluidHandler.ITEM), Action.TAKE, false);
        expect(oneDose != null && oneDose.fluid().getAmount() == 1000, "dropper takes 1000 across rate-limited calls");
        var fillDropper = ManualFluids.stage(source, 0, dropper.getCapability(Capabilities.FluidHandler.ITEM), Action.TAKE_MAX, false);
        expect(fillDropper != null && fillDropper.fluid().getAmount() == 3750, "dropper takes maximum");
        source.setFluidInTank(0, new FluidStack(Fluids.WATER, 7625));
        var partial = ManualFluids.stage(source, 0, fillDropper.container().copy().getCapability(Capabilities.FluidHandler.ITEM), Action.POUR_MAX, false);
        expect(partial != null && partial.fluid().getAmount() == 375 && partial.container().getCapability(Capabilities.FluidHandler.ITEM)
                .getFluidInTank(0).getAmount() == 3375, "dropper leaves excess when NC has only 375 mB free");
        var nearlyFull = new ItemStack(MekanismItems.GAUGE_DROPPER.get());
        nearlyFull.set(MekanismDataComponents.ATTACHED_FLUIDS, new AttachedFluids(List.of(new FluidStack(Fluids.WATER, 15625))));
        var topOff = ManualFluids.stage(source, 0, nearlyFull.getCapability(Capabilities.FluidHandler.ITEM), Action.TAKE_MAX, false);
        expect(topOff != null && topOff.fluid().getAmount() == 375 && topOff.container().getCapability(Capabilities.FluidHandler.ITEM)
                .getFluidInTank(0).getAmount() == 16000, "dropper takes only free space");
        expect(ManualFluids.stage(source, 0, topOff.container().copy().getCapability(Capabilities.FluidHandler.ITEM), Action.TAKE, false) == null,
                "completely full dropper refuses");
        System.out.println("PASS: Mek Gauge Dropper 1000/3750 mB, limited pour/take 375 mB, full refusal");
        var tanks = be.contentHandler.getFluidHandler().getInternalHandler();
        expect(tanks.getTanks() == 2, "real two-tank handler");
        for (int selected = 0; selected < 2; selected++) {
            int other = 1 - selected;
            var fluid = selected == 0 ? Fluids.WATER : Fluids.LAVA;
            var otherFluid = selected == 0 ? Fluids.LAVA : Fluids.WATER;
            tanks.setFluidInTank(selected, new FluidStack(fluid, 250));
            var otherBefore = new FluidStack(otherFluid, 1000);
            tanks.setFluidInTank(other, otherBefore.copy());
            var bucket = new ItemStack(Items.BUCKET);
            expect(ManualFluids.stage(tanks, selected, new FluidBucketWrapper(bucket), Action.TAKE_MAX, true) == null
                    && bucket.is(Items.BUCKET) && tanks.getFluidInTank(selected).getAmount() == 250,
                    "250 mB refuses a real bucket even with 1000 mB in the other tank");
            var exact = ManualFluids.stage(tanks, other, new FluidBucketWrapper(bucket), Action.TAKE, true);
            expect(exact != null && FluidStack.matches(exact.fluid(), otherBefore)
                    && FluidStack.matches(new FluidBucketWrapper(exact.container()).getFluidInTank(0), otherBefore),
                    "real bucket accepts exactly 1000 mB from the other tank");
            var bucketPour = ManualFluids.stage(tanks, other, new FluidBucketWrapper(exact.container()), Action.POUR_MAX, true);
            expect(bucketPour != null && FluidStack.matches(bucketPour.fluid(), otherBefore) && bucketPour.container().is(Items.BUCKET),
                    "real filled bucket offers exactly 1000 mB and becomes an empty bucket");

            var creative = new ItemStack(creativeItem);
            var creativePlan = ManualFluids.stage(tanks, selected,
                    creative.getCapability(Capabilities.FluidHandler.ITEM), Action.TAKE_MAX, false);
            expect(creativePlan == null, "Creative Mek tank must not report a transfer while its contents stay empty: "
                    + (creativePlan == null ? "refused" : creativePlan.fluid().getAmount() + " mB; same item/components="
                            + ItemStack.matches(creativePlan.container(), creative)));
            creative.set(MekanismDataComponents.ATTACHED_FLUIDS.get(), new AttachedFluids(List.of(new FluidStack(fluid, 250))));
            var creativeSource = creative.getCapability(Capabilities.FluidHandler.ITEM);
            expect(creativeSource.getFluidInTank(0).getAmount() == 250
                    && ManualFluids.stage(tanks, selected, creativeSource, Action.POUR_MAX, false) == null,
                    "Creative Mek tank cannot pour 250 mB without consuming it");

            var empty = new ItemStack(tankItem);
            menu.setCarried(empty);
            var take = roundTrip(menu.containerId, processor, selected, 0, Action.TAKE);
            var pour = roundTrip(menu.containerId, processor, selected, 1, Action.POUR);
            var events = new ArrayList<>();
            var carried = menu.getCarried();
            var receiver = carried.copyWithCount(1).getCapability(Capabilities.FluidHandler.ITEM);
            expect(receiver instanceof ComponentBackedFluidHandler && receiver.getFluidInTank(0).isEmpty(),
                    "real Mek capability on an empty Basic Fluid Tank");
            var takePlan = ManualFluids.stage(tanks, take, receiver, Action.TAKE, false);
            expect(takePlan != null && takePlan.fluid().getAmount() == 250 && tanks.getFluidInTank(take).getAmount() == 250
                    && ItemStack.matches(carried, new ItemStack(tankItem)), "stage on copy; no machine or cursor mutation");
            expect(ManualFluids.commitTransfer(tanks, take, takePlan, () -> menu.setCarried(takePlan.container()), events::add)
                    && tanks.getFluidInTank(take).isEmpty() && FluidStack.matches(tanks.getFluidInTank(other), otherBefore)
                    && menu.getCarried().getCapability(Capabilities.FluidHandler.ITEM).getFluidInTank(0).getFluid() == fluid
                    && menu.getCarried().getCapability(Capabilities.FluidHandler.ITEM).getFluidInTank(0).getAmount() == 250
                    && events.equals(List.of(selected == 0 ? SoundEvents.BUCKET_FILL : SoundEvents.BUCKET_FILL_LAVA)),
                    "250 mB into cursor; the other index untouched, one fill sound");
            var item = menu.getCarried().copyWithCount(1).getCapability(Capabilities.FluidHandler.ITEM);
            var pourPlan = ManualFluids.stage(tanks, pour, item, Action.POUR, false);
            expect(pourPlan != null && ManualFluids.commitTransfer(tanks, pour, pourPlan,
                    () -> menu.setCarried(pourPlan.container()), events::add)
                    && tanks.getFluidInTank(pour).getAmount() == 250 && tanks.getFluidInTank(pour).getFluid() == fluid
                    && FluidStack.matches(tanks.getFluidInTank(other), otherBefore)
                    && menu.getCarried().getCapability(Capabilities.FluidHandler.ITEM).getFluidInTank(0).isEmpty()
                    && events.equals(List.of(selected == 0 ? SoundEvents.BUCKET_FILL : SoundEvents.BUCKET_FILL_LAVA,
                            selected == 0 ? SoundEvents.BUCKET_EMPTY : SoundEvents.BUCKET_EMPTY_LAVA)),
                    "250 mB back into its original index; the other index untouched, one empty sound");
            roundTrip(menu.containerId, processor, selected, 0, Action.TAKE_MAX);
            roundTrip(menu.containerId, processor, selected, 1, Action.POUR_MAX);
            var bulk = new igentuman.nc.handler.fluid.FluidStackHandler(2, 8000);
            bulk.setFluidInTank(selected, new FluidStack(fluid, 3750));
            bulk.setFluidInTank(other, otherBefore.copy());
            for (var action : List.of(Action.TAKE, Action.TAKE_MAX, Action.POUR, Action.POUR_MAX)) {
                var copy = menu.getCarried().copy().getCapability(Capabilities.FluidHandler.ITEM);
                var plan = ManualFluids.stage(bulk, selected, copy, action, false);
                int expected = action == Action.TAKE || action == Action.POUR ? 1000 : 2750;
                expect(plan != null && plan.fluid().getAmount() == expected, "dose " + action + ": " + plan);
                expect(ManualFluids.commitTransfer(bulk, selected, plan, () -> menu.setCarried(plan.container()), events::add), "commit");
                var stored = menu.getCarried().getCapability(Capabilities.FluidHandler.ITEM).getFluidInTank(0);
                expect(stored.getAmount() + bulk.getFluidInTank(selected).getAmount() == 3750
                        && FluidStack.matches(bulk.getFluidInTank(other), otherBefore), "conservation and neighbor");
                if (action == Action.TAKE) {
                    var mismatch = menu.getCarried().copy().getCapability(Capabilities.FluidHandler.ITEM);
                    expect(ManualFluids.stage(bulk, other, mismatch, Action.POUR_MAX, false) == null, "wrong fluid");
                }
            }
            expect(bulk.getFluidInTank(selected).getAmount() == 3750 && events.size() == 6, "full restore, one sound per transfer");
        }
        for (int i = 0; i < inventory.items.size(); i++) inventory.setItem(i, new ItemStack(Items.STONE, 64));
        expect(ManualFluids.outputSlot(inventory, new ItemStack(Items.WATER_BUCKET)) == -1, "full inventory refuses result");
        inventory.setItem(7, new ItemStack(Items.BUCKET, 15));
        expect(ManualFluids.outputSlot(inventory, new ItemStack(Items.BUCKET)) == 7, "merge stack");
        inventory.setItem(7, ItemStack.EMPTY);
        expect(ManualFluids.outputSlot(inventory, new ItemStack(Items.WATER_BUCKET)) == 7, "free slot");
        System.out.println("PASS: 1000/2750 mB both ways, conservation, output slots, incompatible fluid");
        System.out.println("PASS: NC gas_scrubber menu/hitboxes and button codec; both tanks round-trip 250 mB with Mek Basic, refuse Creative and partial buckets; buckets still transfer 1000 mB");
    }

    private static void screen(Inventory inventory, UniversalProcessorContainer menu) throws ReflectiveOperationException {
        var screens = new HashMap<MenuType<?>, MenuScreens.ScreenConstructor<?, ?>>();
        var register = igentuman.nc.setup.Client.class.getDeclaredMethod("lambda$registerScreens$2",
                RegisterMenuScreensEvent.class, igentuman.nc.registration.ModEntry.class);
        register.setAccessible(true);
        register.invoke(null, new RegisterMenuScreensEvent(screens), ModEntries.get("gas_scrubber"));
        @SuppressWarnings("unchecked")
        var factory = (MenuScreens.ScreenConstructor<UniversalProcessorContainer, igentuman.nc.screen.UniversalProcessorScreen>)
                screens.get(menu.getType());
        var screen = factory.create(menu, inventory, Component.empty());
        expect(screen.getClass() == igentuman.nc.screen.UniversalProcessorScreen.class && screen.getMenu() == menu,
                "NC screen routing returns exactly UniversalProcessorScreen");
    }

    private static void vanillaFluidTypes() throws ReflectiveOperationException {
        @SuppressWarnings("unchecked")
        var root = (Registry<Registry<?>>) BuiltInRegistries.REGISTRY;
        var types = NeoForgeRegistries.FLUID_TYPES;
        FluidGuiChecks.register(root, types.key().location().toString(), () -> types);
        var field = NeoForgeMod.class.getDeclaredField("VANILLA_FLUID_TYPES");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        var pending = (DeferredRegister<net.neoforged.neoforge.fluids.FluidType>) field.get(null);
        register(types, pending, "minecraft:water");
        register(types, pending, "minecraft:lava");
    }

    private static int roundTrip(int containerId, UniversalProcessorContainer menu, int selected, int button, Action expected) {
        int x = selected == 0 ? 38 : 123;
        var action = ManualFluids.actionForClick(menu.getCarried(), button, expected == Action.TAKE_MAX || expected == Action.POUR_MAX, false);
        var packet = new ServerboundContainerButtonClickPacket(containerId, ManualFluids.button(ManualFluids.tankAt(menu, x, 38), action));
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            ServerboundContainerButtonClickPacket.STREAM_CODEC.encode(buffer, packet);
            var decoded = ServerboundContainerButtonClickPacket.STREAM_CODEC.decode(buffer);
            expect(decoded.containerId() == containerId && ManualFluids.action(decoded.buttonId()) == expected
                    && ManualFluids.tank(decoded.buttonId()) == selected, "button and tank index survive vanilla codec");
            return ManualFluids.tank(decoded.buttonId());
        } finally {
            buffer.release();
        }
    }

    private static net.minecraft.world.item.Item mekanismTank(String id, Object holder) throws ReflectiveOperationException {
        registerMekBlockEntry(BuiltInRegistries.BLOCK, "primaryRegister", id);
        var item = registerMekBlockEntry(BuiltInRegistries.ITEM, "secondaryRegister", id);
        attachContainers(holder);
        return item;
    }

    private static void attachContainers(Object holder) throws ReflectiveOperationException {
        var attach = ItemRegistryObject.class.getDeclaredMethod("attachDefaultContainers", net.neoforged.bus.api.IEventBus.class);
        attach.setAccessible(true);
        attach.invoke(holder, (Object) null);
        var event = RegisterCapabilitiesEvent.class.getDeclaredConstructor();
        event.setAccessible(true);
        var capabilities = ItemRegistryObject.class.getDeclaredMethod("registerCapabilities", RegisterCapabilitiesEvent.class);
        capabilities.setAccessible(true);
        capabilities.invoke(holder, event.newInstance());
    }

    private static <T> T registerMekBlockEntry(Registry<T> registry, String field, String id) throws ReflectiveOperationException {
        var member = DoubleDeferredRegister.class.getDeclaredField(field);
        member.setAccessible(true);
        @SuppressWarnings("unchecked")
        var pending = (DeferredRegister<T>) member.get(MekanismBlocks.BLOCKS);
        return register(registry, pending, id);
    }

    private static <T> T register(Registry<T> registry, DeferredRegister<T> pending, String id) throws ReflectiveOperationException {
        var entries = DeferredRegister.class.getDeclaredField("entries");
        entries.setAccessible(true);
        @SuppressWarnings("unchecked")
        var factories = (Map<net.neoforged.neoforge.registries.DeferredHolder<T, ?>, Supplier<? extends T>>) entries.get(pending);
        var factory = factories.entrySet().stream().filter(e -> e.getKey().getId().toString().equals(id)).findFirst().orElseThrow().getValue();
        return FluidGuiChecks.register(registry, id, factory);
    }

    private static void expect(boolean ok, String label) { if (!ok) throw new AssertionError(label); }
    private ScrubberChecks() {}
}
