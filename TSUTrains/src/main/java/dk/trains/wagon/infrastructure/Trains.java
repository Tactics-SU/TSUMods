package dk.trains.wagon.infrastructure;

import com.simibubi.create.AllBlockEntityTypes;
import com.simibubi.create.AllMountedStorageTypes;
import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.simibubi.create.api.behaviour.movement.MovementBehaviour;
import com.simibubi.create.api.contraption.BlockMovementChecks;
import com.simibubi.create.api.contraption.storage.fluid.MountedFluidStorageType;
import com.simibubi.create.api.contraption.storage.item.MountedItemStorageType;
import com.simibubi.create.content.contraptions.actors.psi.PortableStorageInterfaceBlock;
import com.simibubi.create.content.contraptions.actors.psi.PortableStorageInterfaceMovement;
import com.simibubi.create.content.contraptions.actors.trainControls.ControlsInteractionBehaviour;
import com.simibubi.create.content.contraptions.behaviour.DoorMovingInteraction;
import com.simibubi.create.content.decoration.slidingDoor.SlidingDoorBlock;
import com.simibubi.create.content.decoration.slidingDoor.SlidingDoorMovementBehaviour;

import dk.trains.readout.presentation.internal.client.ClientConfig;
import dk.trains.wagon.infrastructure.client.CargoScreens;
import dk.trains.wagon.infrastructure.client.ConsoleMovement;
import dk.trains.wagon.infrastructure.client.ConsoleRenderer;
import dk.trains.wagon.infrastructure.client.GaugeRenderer;
import dk.trains.wagon.infrastructure.client.GoodsRenderer;
import dk.trains.wagon.infrastructure.client.MovingLights;
import dk.trains.wagon.infrastructure.client.PaintModels;
import dk.trains.wagon.infrastructure.client.PortModels;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BlockEntityTypeAddBlocksEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

@Mod("tsutrains")
public class Trains {
    static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("tsutrains");
    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("tsutrains");
    public static final Supplier<SlidingDoorBlock> DOOR =
            BLOCKS.register(
                    "integrated_door",
                    () ->
                            new IntegratedDoor(
                                    BlockBehaviour.Properties.of()
                                            .strength(2, 1200)
                                            .noOcclusion()
                                            .noLootTable()));

    static final Supplier<ServiceDoor> SERVICE =
            BLOCKS.register(
                    "service_door",
                    () ->
                            new ServiceDoor(
                                    BlockBehaviour.Properties.of()
                                            .strength(2, 1200)
                                            .noOcclusion()
                                            .noLootTable()));
    public static final Supplier<PassengerSeat> PASSENGER_SEAT =
            BLOCKS.register(
                    "passenger_seat",
                    () ->
                            new PassengerSeat(
                                    BlockBehaviour.Properties.of()
                                            .strength(2, 1200)
                                            .noOcclusion()
                                            .noLootTable()));
    public static final Supplier<DriverSeat> DRIVER =
            BLOCKS.register(
                    "driver_seat",
                    () ->
                            new DriverSeat(
                                    BlockBehaviour.Properties.of()
                                            .strength(2, 1200)
                                            .noOcclusion()
                                            .noLootTable()));
    static final Supplier<CabConsole> CONSOLE =
            BLOCKS.register(
                    "cab_console",
                    () ->
                            new CabConsole(
                                    BlockBehaviour.Properties.of()
                                            .strength(2, 1200)
                                            .noOcclusion()
                                            .noLootTable()));

    public static final Supplier<PortableStorageInterfaceBlock> CARGO_PORT =
            BLOCKS.registerBlock(
                    "cargo_port",
                    PortableStorageInterfaceBlock::forItems,
                    BlockBehaviour.Properties.of().strength(2, 1200).noOcclusion().noLootTable());

    public static final Supplier<PortableStorageInterfaceBlock> FLUID_PORT =
            BLOCKS.registerBlock(
                    "fluid_port",
                    PortableStorageInterfaceBlock::forFluids,
                    BlockBehaviour.Properties.of().strength(2, 1200).noOcclusion().noLootTable());

    static final Supplier<Battery> CELL =
            BLOCKS.registerBlock(
                    "battery_cell",
                    Battery::new,
                    BlockBehaviour.Properties.of().strength(2, 1200).noOcclusion().noLootTable());
    static final Supplier<Goods> HOLD =
            BLOCKS.registerBlock(
                    "goods_hold",
                    Goods::new,
                    BlockBehaviour.Properties.of().strength(2, 1200).noOcclusion().noLootTable());
    static final Supplier<Bin> BIN =
            BLOCKS.registerBlock(
                    "cargo_bin",
                    Bin::new,
                    BlockBehaviour.Properties.of().strength(2, 1200).noOcclusion().noLootTable());
    static final Supplier<Vessel> VESSEL =
            BLOCKS.registerBlock(
                    "vessel",
                    Vessel::new,
                    BlockBehaviour.Properties.of().strength(2, 1200).noOcclusion().noLootTable());
    static final Supplier<Gauge> GAUGE =
            BLOCKS.registerBlock(
                    "tank_gauge",
                    Gauge::new,
                    BlockBehaviour.Properties.of().strength(2, 1200).noOcclusion().noLootTable());
    static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, "tsutrains");
    public static final Supplier<BlockEntityType<Gauge.Meter>> METER =
            ENTITIES.register(
                    "tank_gauge",
                    () -> BlockEntityType.Builder.of(Gauge.Meter::new, GAUGE.get()).build(null));

    static final Supplier<BlockEntityType<Vessel.Tank>> TANK =
            ENTITIES.register(
                    "vessel",
                    () -> BlockEntityType.Builder.of(Vessel.Tank::new, VESSEL.get()).build(null));

    static final Supplier<BlockEntityType<Bin.Store>> STORE =
            ENTITIES.register(
                    "cargo_bin",
                    () -> BlockEntityType.Builder.of(Bin.Store::new, BIN.get()).build(null));

    public static final Supplier<BlockEntityType<Goods.Store>> GOODS =
            ENTITIES.register(
                    "goods_hold",
                    () -> BlockEntityType.Builder.of(Goods.Store::new, HOLD.get()).build(null));

    static final Supplier<Engine> ENGINE = Stock.DIESEL.block;
    static final Supplier<Item> LOCOMOTIVE = Stock.DIESEL.item;

    static final Supplier<BlockEntityType<Battery.Store>> BATTERY =
            ENTITIES.register(
                    "battery_cell",
                    () -> BlockEntityType.Builder.of(Battery.Store::new, CELL.get()).build(null));

    public Trains(IEventBus bus, ModContainer container) {
        if (FMLEnvironment.dist.isClient()) {
            ClientConfig.register(container);
            NeoForge.EVENT_BUS.addListener(MovingLights::tick);
            ConsoleRenderer.init();
            PortModels.init(bus);
            GaugeRenderer.init(bus);
            bus.addListener(CargoScreens::register);
            GoodsRenderer.init(bus);
            PaintModels.init(bus);
        }
        bus.addListener(
                (BlockEntityTypeAddBlocksEvent event) ->
                        event.modify(
                                AllBlockEntityTypes.PORTABLE_STORAGE_INTERFACE.get(),
                                CARGO_PORT.get()));
        bus.addListener(
                (BlockEntityTypeAddBlocksEvent event) ->
                        event.modify(
                                AllBlockEntityTypes.PORTABLE_FLUID_INTERFACE.get(),
                                FLUID_PORT.get()));
        TrainConfig.register(container);
        Works.init(bus);
        Sections.init();
        CargoEngine.init();
        Livery.TYPES.register(bus);
        BLOCKS.register(bus);
        ENTITIES.register(bus);
        Battery.init();
        Goods.init();
        GoodsMenu.init();
        Bin.TYPES.register(bus);
        TankMenu.init(bus);
        BinMenu.MENUS.register(bus);
        ITEMS.register(bus);
        bus.addListener(this::setup);
        bus.addListener(
                (BuildCreativeModeTabContentsEvent event) -> {
                    if (event.getTabKey() != CreativeModeTabs.TOOLS_AND_UTILITIES) {
                        return;
                    }
                    for (Stock variant : Stock.values()) {
                        if (variant.available()) {
                            event.accept(variant.item.get());
                        }
                    }
                    event.accept(Works.ITEM.get());
                });
        NeoForge.EVENT_BUS.addListener(WagonProtection::protectPart);
        NeoForge.EVENT_BUS.addListener(WagonProtection::protectControls);
        bus.addListener(
                (BlockEntityTypeAddBlocksEvent event) ->
                        event.modify(AllBlockEntityTypes.SLIDING_DOOR.get(), DOOR.get()));
    }

    private void setup(FMLCommonSetupEvent event) {
        event.enqueueWork(
                () -> {
                    MountedFluidStorageType.REGISTRY.register(
                            VESSEL.get(), AllMountedStorageTypes.FLUID_TANK.get());
                    BlockMovementChecks.registerAttachedCheck(Engine::attached);
                    MountedItemStorageType.REGISTRY.register(BIN.get(), Bin.TYPE.get());
                    MountedItemStorageType.REGISTRY.register(HOLD.get(), Goods.TYPE.get());
                    MovingInteractionBehaviour.REGISTRY.register(GAUGE.get(), new Cargo());
                    for (var stock : Stock.values()) {
                        if (stock.cargo()) {
                            MovingInteractionBehaviour.REGISTRY.register(
                                    stock.block.get(), new Cargo());
                            MovingInteractionBehaviour.REGISTRY.register(
                                    stock.straight.get(), new Cargo());
                        }
                    }
                    MountedItemStorageType.REGISTRY.register(CELL.get(), Battery.TYPE.get());
                    MovementBehaviour.REGISTRY.register(
                            FLUID_PORT.get(), new PortableStorageInterfaceMovement());
                    MovementBehaviour.REGISTRY.register(
                            CARGO_PORT.get(), new PortableStorageInterfaceMovement());
                    MovementBehaviour.REGISTRY.register(CONSOLE.get(), new ConsoleMovement());
                    MovingInteractionBehaviour.REGISTRY.register(
                            CONSOLE.get(), new ControlsInteractionBehaviour());
                    MovementBehaviour.REGISTRY.register(
                            DOOR.get(), new SlidingDoorMovementBehaviour());
                    MovingInteractionBehaviour.REGISTRY.register(
                            SERVICE.get(), new DoorMovingInteraction());
                    MovingInteractionBehaviour.REGISTRY.register(
                            DOOR.get(), new DoorMovingInteraction());
                });
    }
}
