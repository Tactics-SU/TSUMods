package su.tactics.tsuwrench;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

public final class WrenchClick {
    private record Registries(ToolRegistry tools, BlockAdapters blocks) {}
    private static volatile Registries registries;

    static void install(ToolRegistry tools, BlockAdapters blocks) {
        registries = new Registries(tools, blocks);
    }

    /** Only the pinned MI listener uses this guard, at its call to mutate native orientation. */
    public static boolean deferMiRotation(PlayerInteractEvent.RightClickBlock event) {
        var registry = registries;
        if (registry == null || !eligible(event)) return false;
        var tools = registry.tools();
        // MI's tag also contains the Configurator in non-WRENCH modes. Suppress only MI's
        // Shift-rotation of that item; leave its own mode/action untouched and never pack it.
        try {
            if (!industrialHand(tools, event) && !tools.isMekConfigurator(event.getItemStack())) return false;
            var adapter = registry.blocks().select(event.getLevel(), event.getPos());
            return adapter != null && adapter.industrial();
        } catch (RuntimeException | LinkageError failure) {
            TsuWrench.LOG.error("Wrench orientation declined at {}", event.getPos(), failure);
            return true;
        }
    }

    private static boolean eligible(PlayerInteractEvent.RightClickBlock event) {
        var player = event.getEntity();
        return !event.isCanceled() && !player.isSpectator() && player.isShiftKeyDown()
                && event.getLevel().hasChunkAt(event.getPos());
    }

    private static boolean industrialHand(ToolRegistry tools, PlayerInteractEvent.RightClickBlock event) {
        var player = event.getEntity();
        return tools.accepts(player.getMainHandItem()) || (event.getHand() == InteractionHand.OFF_HAND
                && tools.accepts(player.getOffhandItem()));
    }

    /** Called after all RightClickBlock listeners but before the ordinary item/block path. */
    public static void afterRightClickEvent(PlayerInteractEvent.RightClickBlock event) {
        var registry = registries;
        if (registry == null || registry.blocks().adapters().isEmpty() || !eligible(event)) return;
        var player = event.getEntity();
        var level = event.getLevel();
        var pos = event.getPos();
        try {
            if (!industrialHand(registry.tools(), event)) return;
            var adapter = registry.blocks().select(level, pos);
            if (adapter == null) return;
            if (event.getHand() == InteractionHand.OFF_HAND) {
                // Reject direct offhand packets too, including a native MI wrench paired with a main-hand external wrench.
                if (adapter.industrial()) consume(event, InteractionResult.FAIL);
                return;
            }
            boolean denied = event.getUseItem() == TriState.FALSE || event.getUseBlock() == TriState.FALSE;
            consume(event, InteractionResult.FAIL);
            if (denied || player.getCooldowns().isOnCooldown(player.getMainHandItem().getItem())) return;
            // Client claims the gesture without swinging, mutating or playing a sound.
            if (level.isClientSide() || (player instanceof ServerPlayer server && adapter.dismantle(server, pos))) {
                event.setCancellationResult(InteractionResult.CONSUME);
            }
        } catch (RuntimeException | LinkageError failure) {
            consume(event, InteractionResult.FAIL);
            TsuWrench.LOG.error("Wrench refused at {}; no delegated action", pos, failure);
        }
    }

    private static void consume(PlayerInteractEvent.RightClickBlock event, InteractionResult result) {
        event.setCanceled(true);
        event.setCancellationResult(result);
    }

    private WrenchClick() {}
}
