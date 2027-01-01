package su.tactics.research;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.settings.*;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid="tsuresearch",value=Dist.CLIENT)
final class RemoteKey {
    @EventBusSubscriber(modid="tsuresearch",value=Dist.CLIENT)
    static final class Keys {
        static final KeyMapping OPEN=new KeyMapping("key.tsuresearch.remote",KeyConflictContext.IN_GAME,
            KeyModifier.SHIFT,InputConstants.Type.KEYSYM,InputConstants.KEY_T,"key.categories.misc");
        @SubscribeEvent static void register(RegisterKeyMappingsEvent event) { event.register(OPEN); }
    }
    @SubscribeEvent static void tick(ClientTickEvent.Post event) {
        var mc=Minecraft.getInstance();
        while(Keys.OPEN.consumeClick()) {
            if(mc.screen==null && mc.player!=null && mc.isWindowActive())
                PacketDistributor.sendToServer(new Remote.Request());
        }
    }
}
