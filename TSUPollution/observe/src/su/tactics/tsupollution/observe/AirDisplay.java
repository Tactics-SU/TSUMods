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
    private static final class Particles {
        static final DeferredRegister<net.minecraft.core.particles.ParticleType<?>> TYPES=
                DeferredRegister.create(Registries.PARTICLE_TYPE,"tsupollution");
        static final Supplier<SimpleParticleType> SMOG=TYPES.register("smog",()->new SimpleParticleType(false){});
    }
    public static final Supplier<SimpleParticleType> SMOG=()->Particles.SMOG.get();
    private static final ModConfigSpec.Builder SPEC=new ModConfigSpec.Builder();
    public static final ModConfigSpec.BooleanValue CLOUDS=SPEC.define("showSmog",true);
    public static final ModConfigSpec.BooleanValue HAZE=SPEC.define("showHaze",true);
    public static final ModConfigSpec.DoubleValue INTENSITY=SPEC.defineInRange("airIntensity",1.,0.,2.);
    public static final ModConfigSpec.IntValue LIMIT=SPEC.defineInRange("smogLimit",180,0,500);
    public static final ModConfigSpec.BooleanValue ECO=SPEC.define("ecologyDisplay",false);
    public static final ModConfigSpec.BooleanValue WATER=SPEC.define("tintWater",true);
    public static final ModConfigSpec.BooleanValue PLANTS=SPEC.define("tintPlants",true);
    public static final ModConfigSpec CONFIG=SPEC.build();
    static void register(IEventBus bus,ModContainer container) {
        Particles.TYPES.register(bus);container.registerConfig(ModConfig.Type.CLIENT,CONFIG);
    }
    private AirDisplay() {}
}
