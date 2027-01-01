package su.tactics.tsupollution.observe.client;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

@Mod(value="tsupollution",dist=Dist.CLIENT)
@EventBusSubscriber(modid="tsupollution",value=Dist.CLIENT)
public final class ClientSetup {
    @SubscribeEvent public static void particles(net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(su.tactics.tsupollution.observe.AirDisplay.SMOG.get(),Smog::provider);
    }
    @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(Atmosphere::install);
        event.enqueueWork(Terrain::install);
        if(ModList.get().isLoaded("xaeroworldmap")) event.enqueueWork(Overlay::install);
    }
    private static final KeyMapping SETTINGS=new KeyMapping("key.tsupollution.settings",GLFW.GLFW_KEY_UNKNOWN,"key.categories.misc");
    public ClientSetup(ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class, (mod,parent)->new AirScreen(parent));
        NeoForge.EVENT_BUS.addListener(ClientSetup::keyTick);
    }
    @SubscribeEvent public static void keys(RegisterKeyMappingsEvent event){event.register(SETTINGS);}
    private static void keyTick(ClientTickEvent.Post event){
        var mc=Minecraft.getInstance();
        while(SETTINGS.consumeClick()) if(mc.screen==null && mc.level!=null)mc.setScreen(new AirScreen(null));
    }
}
