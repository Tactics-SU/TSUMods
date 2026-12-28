package su.tactics.tsupollution.observe.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import mekanism.api.MekanismAPI;
import mekanism.api.chemical.ChemicalStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import su.tactics.tsupollution.api.PollutionAPI.Kind;
import su.tactics.tsupollution.observe.Combustion;

@Mixin(targets="mekanism.generators.common.tile.TileEntityGasGenerator",remap=false)
abstract class GasBurner {
    @Shadow private double gasUsedLastTick;
    @ModifyExpressionValue(method="onUpdateServer",at=@At(value="INVOKE",target="Lmekanism/generators/common/tile/TileEntityGasGenerator$FuelTank;getStack()Lmekanism/api/chemical/ChemicalStack;"))
    private ChemicalStack tsup$before(ChemicalStack gas,@Share("fuel") LocalRef<ChemicalStack> fuel) {
        fuel.set(gas);return gas;
    }
    @Inject(method="onUpdateServer",at=@At(value="FIELD",opcode=Opcodes.PUTFIELD,ordinal=0,shift=At.Shift.AFTER,
            target="Lmekanism/generators/common/tile/TileEntityGasGenerator;gasUsedLastTick:D"),require=1,allow=1)
    private void tsup$after(CallbackInfoReturnable<Boolean> ci,@Share("fuel") LocalRef<ChemicalStack> fuel) {
        var owner=(BlockEntity)(Object)this;
        var gas=fuel.get();
        if(gas==null || gas.isEmpty() || gasUsedLastTick<=0 || !(owner.getLevel() instanceof ServerLevel level))return;
        Combustion.report(level,owner.getBlockPos(),BuiltInRegistries.BLOCK.getKey(owner.getBlockState().getBlock()),
                "mek_gas",Kind.GAS,gas.getChemicalHolder().unwrapKey().orElseThrow().location(),gasUsedLastTick,0,
                tag->gas.is(TagKey.create(MekanismAPI.CHEMICAL_REGISTRY_NAME,tag)));
    }
}
