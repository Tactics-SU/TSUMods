package su.tactics.tsufixes.mixin.nc;

import igentuman.nc.block_entity.GlobalBlockEntity;
import igentuman.nc.block_entity.UniversalProcessorBE;
import igentuman.nc.block_entity.catalyst.CatalystDef;
import igentuman.nc.block_entity.catalyst.CatalystRegistry;
import igentuman.nc.block_entity.catalyst.CatalystType;
import igentuman.nc.handler.energy.LargeEnergyStorage;
import igentuman.nc.registration.ModEntry;
import igentuman.nc.setup.ModEntries;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.tactics.tsufixes.nc.ChemicalSlots;
import su.tactics.tsufixes.nc.ProcessorEnergy;
import su.tactics.tsufixes.nc.ProcessorRules;

@Mixin(value = GlobalBlockEntity.class, remap = false)
abstract class ProcessorStorageMixin {
    @Shadow @Final @Mutable public LargeEnergyStorage energyStorage;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void tsufixes$init(BlockEntityType<?> type, BlockPos pos, BlockState state, String name, CallbackInfo ci) {
        if (!((Object) this instanceof UniversalProcessorBE be) || name == null) return;
        tsufixes$inputCaps(be);
        if (ProcessorRules.FE.contains(name)) {
            ModEntry entry = ModEntries.get(name);
            var cap = entry.energyCap();
            energyStorage = new ProcessorEnergy(cap.getInputRate(), cap.getOutputRate(),
                    () -> tsufixes$energyUpgrades(be, entry), be::setChanged);
        }
    }

    @ModifyVariable(method = "loadAdditional", at = @At("HEAD"), argsOnly = true)
    private CompoundTag tsufixes$migrateChemical(CompoundTag tag) {
        return (Object) this instanceof UniversalProcessorBE be && ProcessorRules.CHEMICAL.equals(be.name)
                ? ChemicalSlots.migrate(tag) : tag;
    }

    @Inject(method = "loadAdditional", at = @At("RETURN"))
    private void tsufixes$restoreCaps(CompoundTag tag, HolderLookup.Provider provider, CallbackInfo ci) {
        if ((Object) this instanceof UniversalProcessorBE be) tsufixes$inputCaps(be);
    }

    @Inject(method = "saveAdditional", at = @At("RETURN"))
    private void tsufixes$markSchema(CompoundTag tag, HolderLookup.Provider provider, CallbackInfo ci) {
        if ((Object) this instanceof UniversalProcessorBE be && ProcessorRules.CHEMICAL.equals(be.name)) {
            ChemicalSlots.mark(tag);
        }
    }

    @Unique private static void tsufixes$inputCaps(UniversalProcessorBE be) {
        if (be.name == null || be.generatesRecipeEnergy() || !be.hasFluidTanks()) return;
        var entry = ModEntries.get(be.name);
        if (entry == null || entry.fluidCap() == null) return;
        var tanks = be.contentHandler.getFluidHandler().getInternalHandler();
        int inputs = Math.min(tanks.getTanks(), entry.fluidCap().inputTanks.size());
        for (int i = 0; i < inputs; ++i) tanks.setTankCapacity(i, ProcessorRules.INPUT_MB);
    }

    @Unique private static int tsufixes$energyUpgrades(UniversalProcessorBE be, ModEntry entry) {
        var cap = entry.itemCap();
        int slot = cap.inputSlots + cap.outputSlots + cap.globalSlots;
        for (CatalystType type : entry.supportedCatalysts()) {
            if (type == CatalystType.ENERGY) {
                ItemStack stack = be.contentHandler.getItemHandler().getStackInSlot(slot);
                if (stack.isEmpty()) return 0;
                for (CatalystDef def : CatalystRegistry.byType(type)) {
                    if (def.item().get() == stack.getItem()) return stack.getCount();
                }
                return 0;
            }
            ++slot;
        }
        return 0;
    }
}
