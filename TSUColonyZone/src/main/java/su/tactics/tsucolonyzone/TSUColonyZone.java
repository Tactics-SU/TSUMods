package su.tactics.tsucolonyzone;

import net.minecraft.core.Direction;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.StandingAndWallBlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(TSUColonyZone.ID)
public final class TSUColonyZone {
    public static final String ID = "tsucolonyzone";
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);

    private static final DeferredBlock<MarkerBlock> MARKER = BLOCKS.register("marker",
        () -> new MarkerBlock(BlockBehaviour.Properties.of().strength(2).pushReaction(PushReaction.BLOCK), false));
    private static final DeferredBlock<ZoneSignBlock.Standing> SIGN = BLOCKS.register("sign",
        () -> new ZoneSignBlock.Standing(signProperties()));
    private static final DeferredBlock<ZoneSignBlock.Wall> WALL_SIGN = BLOCKS.register("wall_sign",
        () -> new ZoneSignBlock.Wall(signProperties()));

    private static BlockBehaviour.Properties signProperties() {
        return BlockBehaviour.Properties.of().strength(1).noCollission().pushReaction(PushReaction.BLOCK);
    }

    public TSUColonyZone(IEventBus modBus) {
        ITEMS.register("marker", () -> new ZoneItem(MARKER.get()));
        ITEMS.register("sign", () -> new ZoneSignItem(SIGN.get(), WALL_SIGN.get()));
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        modBus.addListener(ZoneNet::register);
        NeoForge.EVENT_BUS.addListener(ServerZones::onTick);
        NeoForge.EVENT_BUS.addListener(ServerZones::onLogin);
        NeoForge.EVENT_BUS.addListener(ServerZones::onDimension);
        NeoForge.EVENT_BUS.addListener(ServerZones::onBreak);
        NeoForge.EVENT_BUS.addListener(ServerZones::onPlace);
    }

    private static boolean mayPlace(BlockPlaceContext context) {
        if (context.getLevel().isClientSide()) return true;
        if (!(context.getPlayer() instanceof ServerPlayer player)) return false;
        if (ServerZones.mayEdit(player, context.getClickedPos())) return true;
        ServerZones.deny(player);
        return false;
    }

    private static final class ZoneItem extends BlockItem {
        ZoneItem(MarkerBlock block) { super(block, new Item.Properties()); }

        @Override public InteractionResult place(BlockPlaceContext context) {
            return mayPlace(context) ? super.place(context) : InteractionResult.FAIL;
        }
    }

    private static final class ZoneSignItem extends StandingAndWallBlockItem {
        ZoneSignItem(ZoneSignBlock.Standing standing, ZoneSignBlock.Wall wall) {
            super(standing, wall, new Item.Properties(), Direction.DOWN);
        }

        @Override public InteractionResult place(BlockPlaceContext context) {
            // Both vanilla candidates use this same target, not the adjacent support.
            return mayPlace(context) ? super.place(context) : InteractionResult.FAIL;
        }
    }
}
