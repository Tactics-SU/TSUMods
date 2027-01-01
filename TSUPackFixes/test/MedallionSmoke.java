package su.tactics.tsufixes.nc;

import java.util.Arrays;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.service.MixinService;

public final class MedallionSmoke {
    public static void main(String[] args) throws Exception {
        MixinBootstrap.init();
        var env = MixinEnvironment.getDefaultEnvironment();
        env.setSide(MixinEnvironment.Side.valueOf(args[0]));
        var transformer = ((MixinSmoke.Service) MixinService.getService()).transformer();
        Mixins.addConfiguration("tsufixes.reliquary.mixins.json");
        String name = "reliquary.item.util.fluid.FluidHandlerHeroMedallion";
        boolean absent = args.length == 2;
        if (absent) {
            assert MedallionSmoke.class.getResource("/" + name.replace('.', '/') + ".class") == null;
            name = "su.tactics.tsufixes.nc.ManualFluids";
        }
        try (var in = MedallionSmoke.class.getResourceAsStream("/" + name.replace('.', '/') + ".class")) {
            byte[] original = in.readAllBytes();
            byte[] result = transformer.transformClass(env, name, original);
            assert absent == Arrays.equals(original, result);
        }
        System.out.println("PASS Medallion Mixin " + args[0] + " absent=" + absent);
    }
}
