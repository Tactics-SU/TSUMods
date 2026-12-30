package dk.trains.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.neoforged.neoforge.items.wrapper.CombinedInvWrapper;
import com.simibubi.create.content.contraptions.actors.psi.PortableItemInterfaceBlockEntity;
import dk.trains.CargoRoute;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value=PortableItemInterfaceBlockEntity.class,remap=false)
abstract class ItemStationMixin {
    @ModifyExpressionValue(method="startTransferringTo",require=1,at=@At(value="INVOKE",
            target="Lcom/simibubi/create/content/contraptions/MountedStorageManager;getAllItems()Lnet/neoforged/neoforge/items/wrapper/CombinedInvWrapper;"))
    private CombinedInvWrapper tsu$selectBin(CombinedInvWrapper all) {
        return CargoRoute.items(all);
    }
}
