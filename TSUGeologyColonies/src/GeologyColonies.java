package su.tactics.geocolonies;

import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.core.blocks.huts.BlockHutMiner;
import com.minecolonies.core.colony.buildings.modules.MinerLevelManagementModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingMiner;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock;
import net.minecraft.world.item.ItemStack;
import tsu.geology.mod.api.ExcavationPlan;
import java.util.*;

@Mod("tsugeologycolonies")
public final class GeologyColonies {
    public GeologyColonies(ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER,LuckyOre.SPEC);
        NeoForge.EVENT_BUS.addListener(this::interact);
    }

    private static void unchanged(ServerPlayer player,String reason) {
        player.sendSystemMessage(Component.literal(reason+". Проект не изменён, бумага сохранена"));
    }

    private void interact(RightClickBlock event) {
        var player=event.getEntity();
        var stack=event.getItemStack();
        if (event.getHand()!=InteractionHand.MAIN_HAND || !player.isShiftKeyDown()
            || !(stack.is(Items.PAPER)||stack.is(Items.BOOK)||stack.is(Items.SHEARS))
            || !(event.getLevel().getBlockState(event.getPos()).getBlock() instanceof BlockHutMiner)) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (!(player instanceof ServerPlayer server) || player.isSpectator()) return;
        if (event.getLevel().dimension()!=Level.OVERWORLD ||
            !(IColonyManager.getInstance().getBuilding(event.getLevel(),event.getPos()) instanceof BuildingMiner hut)
            || !hut.getPosition().equals(event.getPos()) ||
            !hut.getColony().getPermissions().hasPermission(player,Action.MANAGE_HUTS)) {
            player.sendSystemMessage(Component.literal("Нужна хижина в обычном мире и право управления"));
            return;
        }
        var desk=(Desk)hut.getFirstModuleOccurance(MinerLevelManagementModule.class);
        if (stack.is(Items.PAPER)) {
            var items=new ArrayList<ItemStack>();
            for (var item:player.getInventory().items) if (!item.isEmpty()) items.add(item);
            if (!player.getOffhandItem().isEmpty()) items.add(player.getOffhandItem());
            final ExcavationPlan plan;
            try {
                plan=Objects.requireNonNull(ExcavationPlan.estimate(server,items));
            } catch (RuntimeException ex) {
                System.getLogger(GeologyColonies.class.getName()).log(System.Logger.Level.WARNING,
                    "Could not create excavation project",ex);
                unchanged(server,"Ошибка данных разведки");
                return;
            }
            var refusal=Project.issue(desk,plan,()->{ if (!player.isCreative()) stack.shrink(1); });
            if (refusal!=null) {
                unchanged(server,refusal);
                return;
            }
        } else if (stack.is(Items.SHEARS)) desk.geoSet(null);
        if (!stack.is(Items.BOOK)) hut.markDirty();
        player.sendSystemMessage(Component.literal(desk.geoStatus()));
    }
}
