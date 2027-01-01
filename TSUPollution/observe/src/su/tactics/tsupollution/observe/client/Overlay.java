package su.tactics.tsupollution.observe.client;

import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.lwjgl.glfw.GLFW;
import xaero.map.WorldMap;
import xaero.map.gui.GuiMap;

public final class Overlay {
    private static MapLayer layer;
    private static boolean enabled=true, held;
    private static final int[] LEVELS={0,1,5,15,30,100};
    private static int mode;
    private static boolean eco(){return su.tactics.tsupollution.observe.AirDisplay.ECO.get();}
    static void install() {
        Terrain.mapOpen=()->enabled&&mode!=0&&Minecraft.getInstance().screen instanceof GuiMap;
        NeoForge.EVENT_BUS.register(Overlay.class);
    }
    private static void clear() {
        held=false;
        if(layer!=null){layer.shown=null;layer.hovered=null;}
    }
    @SubscribeEvent public static void login(ClientPlayerNetworkEvent.LoggingIn event) {
        clear();
        if(layer==null && WorldMap.mapElementRenderHandler!=null) {
            layer=new MapLayer(()->enabled ? Atmosphere.frame() : null);
            WorldMap.mapElementRenderHandler.add(layer);
        }
    }
    @SubscribeEvent public static void clone(ClientPlayerNetworkEvent.Clone event) {
        clear();
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {clear();}
    @SubscribeEvent public static void opening(ScreenEvent.Opening event){held=false;}
    @SubscribeEvent public static void release(ScreenEvent.KeyReleased.Pre event){if(event.getKeyCode()==GLFW.GLFW_KEY_H)held=false;}
    @SubscribeEvent public static void toggle(ScreenEvent.KeyPressed.Pre event) {
        if(event.getScreen() instanceof GuiMap && event.getKeyCode()==GLFW.GLFW_KEY_H && (event.getModifiers()==0||event.getModifiers()==GLFW.GLFW_MOD_SHIFT&&eco())) {
            event.setCanceled(true);
            if(!held){
                held=true;
                if(event.getModifiers()==0)enabled=!enabled;
                else {mode=(mode+1)%3;enabled=true;}
            }
        }
    }
    @SubscribeEvent public static void before(ScreenEvent.Render.Pre event) {
        if(layer!=null && event.getScreen() instanceof GuiMap){
            if(!eco())mode=0;
            layer.mode=mode;layer.land=mode==0?null:Terrain.land();
            layer.shown=null;layer.hovered=null;
        }
    }
    @SubscribeEvent public static void after(ScreenEvent.Render.Post event) {
        if(!(event.getScreen() instanceof GuiMap) || layer==null || !enabled || layer.shown==null)return;
        var f=layer.shown; var g=event.getGuiGraphics();var font=Minecraft.getInstance().font;
        g.pose().pushPose();g.pose().translate(8,28,350);
        float scale=Math.min(1f,(g.guiWidth()*.44f-8)/164f);g.pose().scale(scale,scale,1);
        if(mode!=0){
            g.fill(0,0,164,104,0xea121c28);
            g.drawString(font,label(mode==1?"damage":"capacity"),6,5,0xffffd68b,false);
            g.drawString(font,"Shift+H",117,5,0xff75e4c2,false);
            for(int i=0;i<5;i++){
                int x=6+31*i;
                g.fill(x,19,x+29,25,LandColors.PALETTE[mode-1][i]|0xff000000);
                double d=LandColors.MIN[mode-1][i];
                g.drawString(font,mode==1?(int)(d*100)+"%":Double.toString(d),x,28,0xffb3c5d3,false);
            }
            var area=layer.land;
            var tile=area==null||!f.dimension().equals(area.dimension())?null:area.get(layer.mx,layer.mz);
            g.fill(6,41,13,48,LandColors.UNKNOWN|0xff000000);
            g.drawString(font,label("unknown"),17,40,0xffb3c5d3,false);
            if(tile==null)g.drawString(font,label(area==null?"waiting":"outside"),6,56,0xfff4f4ef,false);
            else {
                float c=0;for(var cell:f.tiles())if(cell.x()==layer.mx&&cell.z()==layer.mz){c=cell.value();break;}
                // A sparse air frame has no origin. Never claim zero outside its known coverage.
                g.drawString(font,label("air")+": "+(c>0?number(c):"—"),6,54,0xfff4f4ef,false);
                if(!tile.estimated()){
                    g.drawString(font,label("damage")+": "+number(100.*tile.damage())+"%",6,67,0xfff4f4ef,false);
                    g.drawString(font,label("base")+String.format(Locale.ROOT," %.3f",tile.healthy()/4),6,79,0xfff4f4ef,false);
                    g.drawString(font,label("now")+String.format(Locale.ROOT," %.3f",tile.current()/4),6,91,0xffffd68b,false);
                } else g.drawString(font,label("unknown"),6,67,0xffb3c5d3,false);
            }
            g.pose().popPose();return;
        }
        g.fill(0,0,164,68,0xe0121c28);g.fill(0,0,164,17,0xf01c3040);g.fill(0,0,2,17,0xff75e4c2);
        g.drawString(font,"ЗАГРЯЗНЕНИЕ",7,5,0xfff4f4ef,false);
        g.drawString(font,eco()?"H / Shift+H":"H",eco()?93:149,5,0xff75e4c2,false);
        g.drawString(font,"В зоне 25×25",7,22,0xffb3c5d3,false);
        String sum=number(f.sum());g.drawString(font,sum,157-font.width(sum),22,0xfff4f4ef,false);
        for(int i=0;i<LEVELS.length;i++) {
            int x=7+25*i;
            g.fill(x,35,x+24,40,MapFrame.color(i==0?.1:LEVELS[i]) | 0xff000000);
            g.drawString(font,i==0?">0":Integer.toString(LEVELS[i]),x,43,0xffb3c5d3,false);
        }
        var t=layer.hovered;
        g.drawString(font,t==null?"Облако рядом с тобой":"Под курсором",7,56,0xffb3c5d3,false);
        if(t!=null) {String s=number(t.value());g.drawString(font,s,157-font.width(s),56,0xffffd68b,false);}
        g.pose().popPose();
    }
    private static String number(double value){return value>0 && value<.05?"<0.05":String.format(Locale.ROOT,"%.1f",value);}
    private static String label(String key){return net.minecraft.network.chat.Component.translatable("map.tsupollution."+key).getString();}
    private Overlay() {}
}
