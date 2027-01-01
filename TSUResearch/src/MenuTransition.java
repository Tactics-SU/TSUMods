package su.tactics.research;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;

/** Keep the GUI open between Research screens. NeoForge still retires the old server menu and ID. */
record MenuTransition(MenuProvider target) implements MenuProvider {
    static MenuProvider from(AbstractContainerMenu current, MenuProvider next) {
        return current instanceof CenterMenu || current instanceof TreeMenu || current instanceof DeskMenu
            ? new MenuTransition(next) : next;
    }

    @Override public boolean shouldTriggerClientSideContainerClosingOnOpen() { return false; }
    @Override public Component getDisplayName() { return target.getDisplayName(); }
    @Override public AbstractContainerMenu createMenu(int id, Inventory inv, Player player) {
        return target.createMenu(id, inv, player);
    }
    @Override public void writeClientSideData(AbstractContainerMenu menu, RegistryFriendlyByteBuf buf) {
        target.writeClientSideData(menu, buf);
    }
}
