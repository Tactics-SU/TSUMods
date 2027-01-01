package su.tactics.tsufixes.mixin.nc;

import igentuman.nc.container.UniversalProcessorContainer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import org.spongepowered.asm.mixin.Mixin;
import su.tactics.tsufixes.nc.ManualFluids;

@Mixin(value = UniversalProcessorContainer.class, remap = false)
abstract class ProcessorMenuMixin extends AbstractContainerMenu {
    protected ProcessorMenuMixin(MenuType<?> type, int id) { super(type, id); }

    @Override public boolean clickMenuButton(Player player, int id) {
        if (ManualFluids.isButton(id)) return player instanceof ServerPlayer server
                && ManualFluids.handle((UniversalProcessorContainer) (Object) this, server, id);
        return super.clickMenuButton(player, id);
    }
}
