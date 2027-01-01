package su.tactics.tsufixes.mixin.nc;

import igentuman.nc.container.UniversalProcessorContainer;
import igentuman.nc.screen.UniversalProcessorScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.capabilities.Capabilities;
import org.spongepowered.asm.mixin.Mixin;
import su.tactics.tsufixes.nc.ManualFluids;

@Mixin(value = UniversalProcessorScreen.class, remap = false)
abstract class ProcessorScreenMixin extends AbstractContainerScreen<UniversalProcessorContainer> {
    protected ProcessorScreenMixin(UniversalProcessorContainer menu, Inventory inv, Component title) { super(menu, inv, title); }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (minecraft != null && minecraft.gameMode != null) {
            var cursor = menu.getCarried();
            var action = ManualFluids.actionForClick(cursor, button, hasShiftDown(), hasControlDown());
            if (action != null) {
                int tank = ManualFluids.tankAt(menu, x - leftPos, y - topPos);
                if (tank >= 0 && (action == ManualFluids.Action.CLEAR
                        || cursor.getCapability(Capabilities.FluidHandler.ITEM) != null)) {
                    minecraft.gameMode.handleInventoryButtonClick(menu.containerId, ManualFluids.button(tank, action));
                    return true;
                }
            }
        }
        return super.mouseClicked(x, y, button);
    }
}
