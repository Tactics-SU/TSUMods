package dk.blueprint;

import appeng.core.definitions.AEItems;
import de.mari_023.ae2wtlib.api.AE2wtlibComponents;
import net.minecraft.server.level.ServerPlayer;

final class MeSmoke {
    static void addTerminal(ServerPlayer player) {
        var terminal = AEItems.WIRELESS_CRAFTING_TERMINAL.stack();
        terminal.set(AE2wtlibComponents.PICK_BLOCK, true);
        player.getInventory().setItem(1, terminal);
    }
}
