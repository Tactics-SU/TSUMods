package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.events.ServerTickHandler;
import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.context.ItemActionContext;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.UUID;

/** Все ссылки на необязательные классы Create остаются за проверкой загрузчика. */
public final class Rails {
    // TrackBlock returns SUCCESS on the client before Minecraft can call Gadget.use.
    static void onTrackClick(PlayerInteractEvent.RightClickBlock event) {
        var tool = event.getItemStack();
        if (GadgetMode.BLUEPRINTS.matches(tool) && !event.getEntity().isShiftKeyDown()
                && Library.active(tool) && event.getUseBlock().isDefault()
                && track(event.getLevel().getBlockState(event.getPos()))) {
            event.setUseBlock(TriState.FALSE);
        }
    }

    public static boolean enabled() {
        return ModList.get().isLoaded("create");
    }

    public static void capture(ItemActionContext context, ItemStack stack) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        var data = BG2Data.get(player.server.overworld());
        var id = GadgetNBT.getUUID(stack);
        var cells = data.getCopyPasteList(id, false);
        if (cells == null || cells.isEmpty()) return;
        var plan = CreateTracks.capture(player, GadgetNBT.getCopyStartPos(stack), cells);
        if (plan != null) data.addToCopyPaste(id, plan);
    }

    static boolean track(BlockState state) {
        return CreateTracks.track(state);
    }

    static boolean valid(RailPlan.Arc arc, BlockState a, BlockState b) {
        return CreateTracks.valid(arc, a, b);
    }

    public static void schedule(Player player, ItemStack tool, RailPlan plan, net.minecraft.core.BlockPos origin, UUID id) {
        if (!(player instanceof ServerPlayer owner) || !Blueprint.supportsPaste(tool))
            return;
        var job = ServerTickHandler.buildMap.get(id);
        if (!plan.arcs.isEmpty()) RailPlacement.enqueue(owner, job, plan, origin, tool, id);
    }
}
