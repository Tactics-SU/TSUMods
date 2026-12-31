package dk.trains.wagon.infrastructure;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;

import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

final class WagonProtection {
    private static boolean fixed(BlockState floor, BlockState state) {
        if (AllBlocks.BLAZE_BURNER.has(state)) {
            return false;
        }
        return Engine.mounted(floor, state);
    }

    static void protectControls(PlayerInteractEvent.RightClickBlock event) {
        if (event.getItemStack().is(AllItems.WRENCH.get())
                && (Cargo.fixed(
                                event.getLevel(),
                                event.getPos(),
                                event.getLevel().getBlockState(event.getPos()))
                        || fixed(
                                event.getLevel().getBlockState(event.getPos().below()),
                                event.getLevel().getBlockState(event.getPos())))) {
            event.setCanceled(true);
        }
    }

    static void protectPart(BlockEvent.BreakEvent event) {
        var state = event.getState();
        if (state.getBlock() instanceof Engine e && Sections.eligible(e.stock)) {
            var start = Engine.origin(state, event.getPos());
            var back = state.getValue(Engine.BACK);
            var layout = Sections.read(event.getLevel(), start, back, null);
            if (layout == null || layout.mixed()) {
                if (layout == null || layout.loaded(event.getLevel(), start, back)) {
                    event.setCanceled(true);
                    event.getPlayer()
                            .displayClientMessage(
                                    Component.translatable("message.tsutrains.empty_all"), true);
                }
                return;
            }
        }
        if (state.getBlock() instanceof Engine car
                && car.stock.battery()
                && Battery.loaded(event.getLevel(), state, event.getPos(), car.stock)) {
            event.setCanceled(true);
            event.getPlayer()
                    .displayClientMessage(
                            Component.translatable("message.tsutrains.discharge"), true);
            return;
        }
        if (state.getBlock() instanceof Engine wagon
                && wagon.stock.freight()
                && (wagon.stock.goods()
                        ? Goods.loaded(event.getLevel(), state, event.getPos(), wagon.stock)
                        : Bin.loaded(event.getLevel(), state, event.getPos(), wagon.stock))) {
            event.setCanceled(true);
            event.getPlayer()
                    .displayClientMessage(Component.translatable("message.tsutrains.unload"), true);
            return;
        }
        if (state.getBlock() instanceof Engine body
                && body.stock.tanker()
                && Cargo.loaded(event.getLevel(), state, event.getPos())) {
            event.setCanceled(true);
            event.getPlayer()
                    .displayClientMessage(Component.translatable("message.tsutrains.drain"), true);
            return;
        }
        if (!state.is(Trains.DOOR.get()) && !state.is(Trains.SERVICE.get())) {
            if (Cargo.fixed(event.getLevel(), event.getPos(), state)
                    || Fitting.equipment(state)
                            && fixed(
                                    event.getLevel().getBlockState(event.getPos().below()),
                                    state)) {
                event.setCanceled(true);
            }
            return;
        }
        int height = state.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER ? 2 : 1;
        var floor = event.getLevel().getBlockState(event.getPos().below(height));
        if (Engine.mounted(floor, state)) {
            event.setCanceled(true);
        }
    }
}
