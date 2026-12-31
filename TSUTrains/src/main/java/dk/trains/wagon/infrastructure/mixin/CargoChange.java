package dk.trains.wagon.infrastructure.mixin;

import com.simibubi.create.content.contraptions.minecart.TrainCargoManager;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = TrainCargoManager.class, remap = false)
public interface CargoChange {
    @Invoker("changeDetected")
    void tsu$changeDetected();
}
