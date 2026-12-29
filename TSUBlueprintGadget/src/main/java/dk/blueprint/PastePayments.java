package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.events.ServerBuildList;
import com.direwolf20.buildinggadgets2.common.events.ServerTickHandler;
import com.direwolf20.buildinggadgets2.setup.BG2DataComponents;
import com.direwolf20.buildinggadgets2.setup.Registration;
import com.direwolf20.buildinggadgets2.util.BuildingUtils;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;

/** Server thread only. BG2 reserves FE when planning and may skip cells later. */
public final class PastePayments {
    private static final Map<ServerBuildList, PastePayments> jobs = new IdentityHashMap<>();
    private final ServerPlayer owner;
    private final ItemStack tool;
    private final UUID gadget;
    private final int fee;
    private int reserved;

    private PastePayments(ServerPlayer owner, ItemStack tool, int reserved) {
        this.owner = owner;
        this.tool = tool;
        gadget = GadgetNBT.getUUID(tool);
        fee = BuildingUtils.getEnergyCost(tool);
        this.reserved = reserved;
    }

    public static void register(Player player, ItemStack tool, UUID id, int reserved) {
        if (!(player instanceof ServerPlayer owner) || !GadgetMode.BLUEPRINTS.matches(tool)) return;
        var job = ServerTickHandler.buildMap.get(id);
        if (job != null) jobs.put(job, new PastePayments(owner, tool, Math.max(0, reserved)));
    }

    static boolean running(ServerPlayer player, ItemStack tool, BlockPos origin) {
        var id = GadgetNBT.getUUID(tool);
        for (var entry : jobs.entrySet()) {
            var job = entry.getKey();
            var payment = entry.getValue();
            if (job.level == player.level() && origin.equals(job.lookingAt)
                    && (payment.tool == tool || payment.gadget.equals(id))
                    && ServerTickHandler.buildMap.get(job.buildUUID) == job) return true;
        }
        return false;
    }

    // A render block belongs to a placement already in progress, even in replace mode.
    public static boolean occupied(ServerBuildList job, BlockPos pos, BlockState desired) {
        if (!jobs.containsKey(job)) return false;
        var current = job.level.getBlockState(pos);
        return current == desired || current.is(Registration.RenderBlock.get());
    }

    public static void committed(ServerBuildList job) {
        var payment = jobs.get(job);
        if (payment != null) payment.reserved = Math.max(0, payment.reserved - payment.fee);
    }

    static void logout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        // Settle before the inventory is saved. BG2 would stop this queue on the next tick.
        jobs.entrySet().removeIf(entry -> {
            if (entry.getValue().owner != player) return false;
            ServerTickHandler.stopBuilding(entry.getKey().buildUUID);
            entry.getValue().refund();
            return true;
        });
    }

    static void settle(boolean stopping) {
        jobs.entrySet().removeIf(entry -> {
            var job = entry.getKey();
            if (!stopping && !job.statePosList.isEmpty()
                    && ServerTickHandler.buildMap.get(job.buildUUID) == job) return false;
            entry.getValue().refund();
            return true;
        });
    }

    private void refund() {
        if (reserved <= 0) return;
        var target = tool;
        // Inventory clicks can replace the original stack with a copy.
        var inventory = owner.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            var stack = inventory.getItem(i);
            if (stack.getItem() instanceof Blueprint.Gadget && gadget.equals(stack.get(BG2DataComponents.GADGET_UUID))) {
                target = stack;
                break;
            }
        }
        if (!(target.getItem() instanceof Blueprint.Gadget item)) return;
        long balance = (long) BuildingUtils.getEnergyStored(target) + reserved;
        target.set(BG2DataComponents.FORGE_ENERGY, (int) Math.min(item.getEnergyMax(), balance));
    }
}
