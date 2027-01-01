package su.tactics.tsurails;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(TSURails.ID)
public final class TSURails {
    public static final String ID="tsurails";
    private static final ResourceKey<CreativeModeTab> REDSTONE_TAB = ResourceKey.create(Registries.CREATIVE_MODE_TAB,ResourceLocation.withDefaultNamespace("redstone_blocks"));
    private static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks(ID);
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(ID);
    public static final DeferredBlock<RouteRail> CROSSING=BLOCKS.register("junction",()->new RouteRail(BlockBehaviour.Properties.ofFullCopy(Blocks.RAIL)));
    public static final DeferredItem<BlockItem> CROSSING_ITEM=ITEMS.registerSimpleBlockItem(CROSSING);
    public static final DeferredBlock<OneWay.Plain> ARROW=BLOCKS.register("one_way",()->new OneWay.Plain(BlockBehaviour.Properties.ofFullCopy(Blocks.RAIL)));
    public static final DeferredBlock<OneWay.Boost> BOOST=BLOCKS.register("one_way_boost",()->new OneWay.Boost(BlockBehaviour.Properties.ofFullCopy(Blocks.POWERED_RAIL)));
    public static final DeferredBlock<Signal> SIGNAL=BLOCKS.register("signal",()->new Signal(BlockBehaviour.Properties.ofFullCopy(Blocks.RAIL),false));
    public static final DeferredBlock<Signal> CHAIN=BLOCKS.register("chain_signal",()->new Signal(BlockBehaviour.Properties.ofFullCopy(Blocks.RAIL),true));
    private static final DeferredItem<BlockItem> ARROW_ITEM=ITEMS.registerSimpleBlockItem(ARROW);
    private static final DeferredItem<BlockItem> BOOST_ITEM=ITEMS.registerSimpleBlockItem(BOOST);
    private static final DeferredItem<BlockItem> SIGNAL_ITEM=ITEMS.registerSimpleBlockItem(SIGNAL);
    private static final DeferredItem<BlockItem> CHAIN_ITEM=ITEMS.registerSimpleBlockItem(CHAIN);
    public static final DeferredBlock<RouteRail> CROSSING_BOOST=BLOCKS.register("junction_boost",()->new RouteRail.Boost(BlockBehaviour.Properties.ofFullCopy(Blocks.RAIL)));
    public static final DeferredBlock<Signal> SIGNAL_BOOST=BLOCKS.register("signal_boost",()->new Signal.Boost(BlockBehaviour.Properties.ofFullCopy(Blocks.RAIL),false));
    public static final DeferredBlock<Signal> CHAIN_BOOST=BLOCKS.register("chain_signal_boost",()->new Signal.Boost(BlockBehaviour.Properties.ofFullCopy(Blocks.RAIL),true));
    private static final DeferredItem<BlockItem> CROSSING_BOOST_ITEM=ITEMS.registerSimpleBlockItem(CROSSING_BOOST);
    private static final DeferredItem<BlockItem> SIGNAL_BOOST_ITEM=ITEMS.registerSimpleBlockItem(SIGNAL_BOOST);
    private static final DeferredItem<BlockItem> CHAIN_BOOST_ITEM=ITEMS.registerSimpleBlockItem(CHAIN_BOOST);

    public static final DeferredBlock<BufferStopBlock> BUFFER=BLOCKS.register("buffer_stop",
            () -> new BufferStopBlock(BlockBehaviour.Properties.of().strength(3.0f).noOcclusion()));
    private static final DeferredItem<BlockItem> BUFFER_ITEM=ITEMS.registerSimpleBlockItem(BUFFER);

    public TSURails(IEventBus bus){
        // Both chunk palettes and serialized item stacks can outlive the old mod.
        ResourceLocation former=ResourceLocation.fromNamespaceAndPath("tsurailbuffer", "buffer_stop");
        BLOCKS.addAlias(former, BUFFER.getId());
        ITEMS.addAlias(former, BUFFER_ITEM.getId());
        BLOCKS.register(bus);ITEMS.register(bus);bus.addListener(TSURails::creative);
        NeoForge.EVENT_BUS.addListener(BufferEvents::onEntityTick);
        NeoForge.EVENT_BUS.addListener(RailTraffic::tick);
        NeoForge.EVENT_BUS.addListener(RailPower::loadChunk);
        NeoForge.EVENT_BUS.addListener(RailPower::unloadChunk);
        NeoForge.EVENT_BUS.addListener(RailPower::unloadLevel);
        NeoForge.EVENT_BUS.addListener(RailPower::afterTick);
    }
    private static void creative(BuildCreativeModeTabContentsEvent event){
        if(event.getTabKey().equals(REDSTONE_TAB)){
            event.accept(CROSSING_ITEM.get());event.accept(ARROW_ITEM.get());
            event.accept(SIGNAL_ITEM.get());event.accept(CHAIN_ITEM.get());
            event.accept(CROSSING_BOOST_ITEM.get());event.accept(BOOST_ITEM.get());
            event.accept(SIGNAL_BOOST_ITEM.get());event.accept(CHAIN_BOOST_ITEM.get());
            event.accept(BUFFER_ITEM.get());
        }
    }
}
