package dk.trains.wagon.infrastructure.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.simibubi.create.content.contraptions.actors.psi.PortableItemInterfaceBlockEntity;

import dk.trains.wagon.infrastructure.CargoRoute;

import net.neoforged.neoforge.items.wrapper.CombinedInvWrapper;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = PortableItemInterfaceBlockEntity.class, remap = false)
abstract class ItemStationMixin {
    @ModifyExpressionValue(
            method = "startTransferringTo",
            require = 1,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/simibubi/create/content/contraptions/"
                                        + "MountedStorageManager;getAllItems()Lnet/neoforged/neoforge/items/"
                                        + "wrapper/CombinedInvWrapper;"))
    private CombinedInvWrapper tsu$selectBin(CombinedInvWrapper all) {
        return CargoRoute.items(all);
    }
}
