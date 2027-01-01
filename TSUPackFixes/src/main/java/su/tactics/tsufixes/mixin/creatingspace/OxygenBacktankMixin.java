package su.tactics.tsufixes.mixin.creatingspace;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.rae.creatingspace.content.life_support.spacesuit.OxygenBacktankBlockEntity", remap = false)
public abstract class OxygenBacktankMixin {
    @Shadow @Final private FluidTank OXYGEN_TANK;
    @Shadow public int oxygenLevel;

    @Unique private static final ResourceLocation tsufixes$oxygen = ResourceLocation.fromNamespaceAndPath("creatingspace", "liquid_oxygen");
    @Unique private static final String LEVEL = "Lcom/rae/creatingspace/content/life_support/spacesuit/OxygenBacktankBlockEntity;oxygenLevel:I";
    @Unique private static final String NBT = "(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V";

    // A pipe can transfer oxygen between the last tick and a save/update packet.
    @ModifyExpressionValue(method = "write" + NBT, at = @At(value = "FIELD", target = LEVEL, opcode = Opcodes.GETFIELD), require = 1)
    private int tsufixes$saveTankAmount(int cachedLevel) {
        return OXYGEN_TANK.getFluidAmount();
    }

    // Stock read() has already installed the enchanted capacity here. Restore both views before
    // the client compares oxygenLevel for the filled effect. setFluid does not send updates.
    @Inject(method = "read" + NBT, at = @At(value = "FIELD", target = LEVEL, opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER), require = 1)
    private void tsufixes$restoreTank(CallbackInfo ci) {
        oxygenLevel = Math.max(0, Math.min(oxygenLevel, OXYGEN_TANK.getCapacity()));
        OXYGEN_TANK.setFluid(oxygenLevel == 0 ? FluidStack.EMPTY
                : new FluidStack(BuiltInRegistries.FLUID.get(tsufixes$oxygen), oxygenLevel));
    }
}
