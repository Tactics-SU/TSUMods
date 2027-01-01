package su.tactics.tsufixes.mixin.nc;

import igentuman.nc.setup.entries.Processors;
import igentuman.nc.util.SlotsLayout;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;
import su.tactics.tsufixes.nc.ProcessorRules;

@Mixin(value = Processors.class, remap = false)
abstract class ProcessorDefinitionMixin {
    @ModifyArgs(method = "processors", at = @At(value = "INVOKE",
            target = "Ligentuman/nc/setup/entries/Processors;proc(Ljava/lang/String;IIIII)V"), require = 19, allow = 19)
    private static void tsufixes$addChemicalInput(Args args) {
        if (ProcessorRules.CHEMICAL.equals(args.get(0))) args.set(2, 1);
    }

    @Redirect(method = "proc", at = @At(value = "INVOKE", target =
            "Ligentuman/nc/util/SlotsLayout;forProcessor(IIII)Ligentuman/nc/util/SlotsLayout;"))
    private static SlotsLayout tsufixes$layout(int itemsIn, int fluidsIn, int itemsOut, int fluidsOut) {
        // 1.3.6 does not provide a three-input/two-output preset.
        if (itemsIn == 1 && fluidsIn == 2 && itemsOut == 0 && fluidsOut == 2) {
            return SlotsLayout.create().addInput(30, 30).addInput(50, 20).addInput(50, 40)
                    .addOutput(115, 30).addOutput(135, 30);
        }
        return SlotsLayout.forProcessor(itemsIn, fluidsIn, itemsOut, fluidsOut);
    }
}
