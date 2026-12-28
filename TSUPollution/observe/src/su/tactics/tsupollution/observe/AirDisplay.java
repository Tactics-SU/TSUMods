package su.tactics.tsupollution.observe;

import java.util.function.Supplier;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Common registration only. No particle packets: rendering is driven by Cloud. */
public final class AirDisplay {
    private static final DeferredRegister<net.minecraft.core.particles.ParticleType<?>> TYPES=
            DeferredRegister.create(Registries.PARTICLE_TYPE,"tsupollution");
    public static final Supplier<SimpleParticleType> SMOG=TYPES.register("smog",()->new SimpleParticleType(false){});
    private static final ModConfigSpec.Builder SPEC=new ModConfigSpec.Builder();
    public static final ModConfigSpec.BooleanValue CLOUDS=SPEC.define("showSmog",true);
    public static final ModConfigSpec.BooleanValue HAZE=SPEC.define("showHaze",true);
    public static final ModConfigSpec.DoubleValue INTENSITY=SPEC.defineInRange("airIntensity",1.,0.,2.);
    public static final ModConfigSpec.IntValue LIMIT=SPEC.defineInRange("smogLimit",180,0,500);
    static void register(IEventBus bus,ModContainer container) {
        TYPES.register(bus);container.registerConfig(ModConfig.Type.CLIENT,SPEC.build());
    }
    private AirDisplay() {}
}
