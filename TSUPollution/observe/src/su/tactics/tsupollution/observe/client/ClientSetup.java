package su.tactics.tsupollution.observe.client;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

@EventBusSubscriber(modid="tsupollution",value=Dist.CLIENT)
public final class ClientSetup {
    @SubscribeEvent public static void particles(net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(su.tactics.tsupollution.observe.AirDisplay.SMOG.get(),Smog::provider);
    }
    @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(Atmosphere::install);
        if(ModList.get().isLoaded("xaeroworldmap")) event.enqueueWork(Overlay::install);
    }
    private ClientSetup() {}
}
