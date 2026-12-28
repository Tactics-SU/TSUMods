package dk.tracks;

import com.simibubi.create.content.trains.track.TrackPlacement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.settings.IKeyConflictContext;
import org.lwjgl.glfw.GLFW;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid="tsulongtracks",value=Dist.CLIENT)
public final class GradeControls {
    @EventBusSubscriber(modid="tsulongtracks",value=Dist.CLIENT)
    static class Keys {
        static final KeyMapping OPEN=new KeyMapping("key.tsulongtracks.settings",GLFW.GLFW_KEY_G,"key.categories.gameplay");
        @SubscribeEvent static void register(RegisterKeyMappingsEvent event) {
            OPEN.setKeyConflictContext(new IKeyConflictContext() {
                public boolean isActive() { return canOpen(); }
                public boolean conflicts(IKeyConflictContext other) { return other==this; }
            });
            event.register(OPEN);
        }
    }

    private static boolean canOpen() {
        var mc=Minecraft.getInstance();
        return mc.screen==null && mc.getOverlay()==null && GradeSettings.holding(mc.player);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        while(Keys.OPEN.consumeClick()) if(canOpen()) {
            var mc=Minecraft.getInstance();
            mc.setScreen(new GradeScreen(GradeSettings.get(mc.player)));
        }
    }

    private static boolean active(Minecraft mc) {
        return mc.player != null && mc.screen == null && mc.options.keySprint.isDown()
                && GradeMode.selecting(mc.player);
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void scroll(InputEvent.MouseScrollingEvent event) {
        var mc = Minecraft.getInstance();
        if (!active(mc) || event.getScrollDeltaY()==0 || event.isLeftDown() || event.isRightDown()) return;
        event.setCanceled(true);
        var mode = new GradeMode(!GradeMode.enabled(mc.player));
        mode.apply(mc.player);
        TrackPlacement.cached = null;
        PacketDistributor.sendToServer(mode);
    }

    private static String blocks(double length) {
        return Math.abs(length-Math.rint(length))<1e-8?Long.toString(Math.round(length))
                :String.format(java.util.Locale.ROOT,"%.2f",length);
    }

    @SubscribeEvent
    public static void overlay(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (!active(mc) || mc.options.hideGui) return;
        boolean smart = GradeMode.enabled(mc.player);
        var text = Component.translatable(smart ? "tsulongtracks.mode.smart" : "tsulongtracks.mode.create",
                mc.options.keySprint.getTranslatedKeyMessage());
        var info = TrackPlacement.cached;
        if (smart && info != null) {
            var curve = ((dk.tracks.mixin.PlacementAccess)info).longTracks$curve();
            var g = curve == null ? null : SmartGrade.of(curve);
            if (g != null) text.append("  ·  "+g.ratio()+"  ["+g.before+" + "+blocks(g.entryBend())+" + "+blocks(g.span-g.before-g.after-g.entryBend()-g.exitBend())+" + "+blocks(g.exitBend())+" + "+blocks(g.after)+"]");
            else if (curve != null) text.append("  → Create");
        }
        int limit=GradeSettings.get(mc.player).maxDistance();
        var gui = event.getGuiGraphics();
        var target=dk.tracks.mixin.HoverAccess.longTracks$target();
        var from=mc.player.getMainHandItem().get(com.simibubi.create.AllDataComponents.TRACK_CONNECTING_FROM);
        if(info!=null && target!=null && from!=null){
            double sq=GradeSettings.horizontalSquared(from.pos(),target);
            double distance=Math.sqrt(sq);
            String label=distance==Math.rint(distance)?Integer.toString((int)distance)
                    :String.format(java.util.Locale.ROOT,"%.2f",Math.ceil(distance*100)/100);
            if(limit>0)label+=" / "+limit;
            gui.drawCenteredString(mc.font,"XZ  "+label,gui.guiWidth()/2,gui.guiHeight()/2-50,
                    limit>0 && sq>limit*limit?0xff7777:0xffe1a1);
        }
        gui.drawCenteredString(mc.font,text,gui.guiWidth()/2,gui.guiHeight()/2-38,smart?0x89ffbc:0xffffff);
    }
}
