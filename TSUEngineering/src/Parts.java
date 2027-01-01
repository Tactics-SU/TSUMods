package su.tactics.engineering;

import java.util.function.Supplier;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.capabilities.*;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod("tsuengineering")
public final class Parts {
    static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("tsuengineering");
    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("tsuengineering");
    static final DeferredRegister<BlockEntityType<?>> TYPES =
        DeferredRegister.create(net.minecraft.core.registries.Registries.BLOCK_ENTITY_TYPE,"tsuengineering");
    static final Supplier<Block> CASE = part("casing", () -> new Block(Block.Properties.of().strength(3)));
    static final Supplier<Block> PORT = part("item_port", Port.Face::new);
    static final Supplier<Block> DRIVE = part("shaft_drive", Drive.Face::new);
    static final Supplier<Block> ELECTRIC = part("electric_drive",ElectricDrive.Face::new);
    static final Supplier<BlockEntityType<ElectricDrive>> ELECTRIC_TYPE = TYPES.register("electric_drive",
        () -> BlockEntityType.Builder.of(ElectricDrive::new,ELECTRIC.get()).build(null));
    static final Supplier<Block> ENERGY = part("energy_input",EnergyInput.Face::new);
    static final Supplier<BlockEntityType<EnergyInput>> ENERGY_TYPE = TYPES.register("energy_input",
        () -> BlockEntityType.Builder.of(EnergyInput::new,ENERGY.get()).build(null));
    static final Supplier<Block> DATA = part("data_port", () -> new Socket.Face(2,true));
    static final Supplier<Block> CLIP = part("cable_clip", () -> new Socket.Face(2,false));
    static final Supplier<Block> BOX = part("junction", () -> new Socket.Face(4,false));
    static final Supplier<Item> CABLE = ITEMS.register("data_cable", () -> new Reel());
    static final Supplier<BlockEntityType<Socket>> SOCKET = TYPES.register("socket",
        () -> BlockEntityType.Builder.of(Socket::new,DATA.get(),CLIP.get(),BOX.get()).build(null));
    static final Supplier<BlockEntityType<Port>> PORT_TYPE = TYPES.register("item_port",
        () -> BlockEntityType.Builder.of(Port::new, PORT.get()).build(null));
    static final Supplier<BlockEntityType<Drive>> DRIVE_TYPE = TYPES.register("shaft_drive",
        () -> BlockEntityType.Builder.of(Drive::new, DRIVE.get()).build(null));

    private static Supplier<Block> part(String id, Supplier<Block> factory) {
        Supplier<Block> b = BLOCKS.register(id, factory);
        ITEMS.register(id, () -> (id.equals("item_port") || id.equals("electric_drive") || id.equals("energy_input")) ? new su.tactics.engineering.api.Portable.Item(b.get()) : new BlockItem(b.get(),new Item.Properties()));
        return b;
    }

    public Parts(IEventBus bus,net.neoforged.fml.ModContainer container) {
        container.registerConfig(net.neoforged.fml.config.ModConfig.Type.SERVER,ElectricDrive.SPEC);
        bus.addListener((RegisterCapabilitiesEvent e) -> e.registerBlockEntity(
            Capabilities.EnergyStorage.BLOCK,ELECTRIC_TYPE.get(),ElectricDrive::input));
        bus.addListener((RegisterCapabilitiesEvent e) -> e.registerBlockEntity(
            Capabilities.EnergyStorage.BLOCK,ENERGY_TYPE.get(),EnergyInput::input));
        BLOCKS.register(bus);
        ITEMS.register(bus);
        TYPES.register(bus);
        PanelMenu.register(bus);
        bus.addListener((RegisterCapabilitiesEvent e) -> e.registerBlockEntity(
            Capabilities.ItemHandler.BLOCK, PORT_TYPE.get(), (port,side) -> port.automation));
        if (net.neoforged.fml.ModList.get().isLoaded("tsuwrench")) WrenchBridge.install(bus);
    }
}
