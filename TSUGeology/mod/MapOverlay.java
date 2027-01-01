package tsu.geology.mod;

import java.lang.reflect.Field;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import tsu.geology.mod.api.DepositMark;
import static tsu.geology.mod.MapCache.*;
import static org.lwjgl.glfw.GLFW.*;

@EventBusSubscriber(modid="tsugeology",value=Dist.CLIENT)
public final class MapOverlay {
    private static boolean visible,held,unsupported;
    static boolean fieldLayer=true;
    private static final MapCache cache=new MapCache();
    private static Field x,z,scale,dim;
    @SubscribeEvent public static void login(ClientPlayerNetworkEvent.LoggingIn e){
        reset();
        var connection=e.getConnection();
        TSUGeology.receiver=(sheet,ctx)->{if(ctx.connection()==connection&&ProbeOverlay.debug)cache.accept(sheet);};
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e){
        TSUGeology.receiver=(sheet,ctx)->{};cache.reset();held=false;
    }
    static void reset(){cache.reset();held=false;visible=false;Layers.reset();}
    public static List<DepositMark> snapshot(){return cache.sheet==null?List.of():cache.sheet.marks();}
    private static boolean map(ScreenEvent event){return event.getScreen().getClass().getName().equals("xaero.map.gui.GuiMap");}
    @SubscribeEvent public static void key(ScreenEvent.KeyPressed.Pre e){
        if(!ProbeOverlay.debug||!map(e)||e.getKeyCode()!=GLFW_KEY_G)return;
        int mods=e.getModifiers();
        if(mods!=0&&mods!=GLFW_MOD_SHIFT&&mods!=GLFW_MOD_CONTROL)return;
        if(!held){
            if(mods==0)visible=!visible;
            else {
                visible=true;
                if(mods==GLFW_MOD_SHIFT)Layers.mode=(Layers.mode+1)%Layers.MODES.length;
                else Layers.cycle(cache.sheet);
            }
        }
        held=true;e.setCanceled(true);
    }
    @SubscribeEvent public static void release(ScreenEvent.KeyReleased.Pre e){if(e.getKeyCode()==GLFW_KEY_G)held=false;}
    @SubscribeEvent public static void close(ScreenEvent.Closing e){if(map(e))held=false;}
    private static Field field(Class<?> type,String name)throws ReflectiveOperationException {
        var f=type.getDeclaredField(name);if(!f.trySetAccessible())throw new IllegalAccessException(name);return f;
    }
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.HIGH)
    public static void render(ScreenEvent.Render.Post e){
        if(!map(e)||unsupported)return;
        var screen=e.getScreen();var mc=Minecraft.getInstance();var g=e.getGuiGraphics();
        if(mc.getConnection()==null)return;
        double cx,cz,s;
        try {
            if(dim==null){var type=screen.getClass();x=field(type,"cameraX");z=field(type,"cameraZ");scale=field(type,"scale");dim=field(type,"lastViewedDimensionId");}
            if(!Level.OVERWORLD.equals(dim.get(screen)))return;
            cx=x.getDouble(screen);cz=z.getDouble(screen);s=scale.getDouble(screen)/mc.getWindow().getGuiScale();
        } catch(ReflectiveOperationException|SecurityException|IllegalArgumentException ex){
            unsupported=true;System.err.println("[TSUGeology] Xaero overlay disabled: "+ex);return;
        }
        if(!(s>0 && Math.abs(cx)<=30000000 && Math.abs(cz)<=30000000))return;
        int w=screen.width,h=screen.height;
        if(!visible&&fieldLayer&&mc.player!=null&&mc.player.level().dimension()==Level.OVERWORLD)
            FieldLayer.draw(g,mc,cx,cz,s,w,h,e.getMouseX(),e.getMouseY());
        if(!ProbeOverlay.debug)return;
        if(!visible){g.drawString(mc.font,"G: Ресурсы",w-10-mc.font.width("G: Ресурсы"),30,0xffdddddd);return;}
        var view=new MapSheet.View((int)Math.floor(cx),(int)Math.floor(cz),radius(w,s),radius(h,s));
        var request=Layers.mode==7?null:cache.request(view,System.nanoTime());
        if(request!=null)PacketDistributor.sendToServer(request);
        String status=cache.sheet==null||!cache.sheet.view().covers(view)?"Загрузка…":
            cache.sheet.truncated()?"Приблизь карту":Math.max(w,h)>16000*s?"Обзор до ±8 км":"Наведи на залежь";
        new Layers(g,cache.sheet,cx,cz,s,e.getMouseX(),e.getMouseY(),status);
    }
}
