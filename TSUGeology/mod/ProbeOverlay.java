package tsu.geology.mod;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import static tsu.geology.mod.Probe.*;

@EventBusSubscriber(modid="tsugeology",value=Dist.CLIENT)
public final class ProbeOverlay {
    static boolean debug;
    static final Deque<Probe> history=new ArrayDeque<>();
    static String summary="";
    static void reset(){debug=false;MapOverlay.reset();history.clear();summary="";}
    @SubscribeEvent public static void login(ClientPlayerNetworkEvent.LoggingIn e){
        reset();var connection=e.getConnection();
        TSUGeology.onProbe=(p,ctx)->{
            if(ctx.connection()!=connection)return;
            if(!p.enabled()){reset();return;}
            debug=true;
            if(p.cells().length==0)return;
            if(history.size()==32)history.removeLast();history.addFirst(p);summary=p.summary();
        };
    }
    @SubscribeEvent public static void clone(ClientPlayerNetworkEvent.Clone e){reset();}
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e){TSUGeology.onProbe=(p,c)->{};reset();}
    private static Probe current(){
        var mc=Minecraft.getInstance();var player=mc.player;
        if(!debug||mc.screen!=null||mc.options.hideGui||player==null||player.level().dimension()!=Level.OVERWORLD)return null;
        for(var item:player.getHandSlots())if(BuiltInRegistries.ITEM.getKey(item.getItem()).toString().equals("tsugeology:hammer"))return history.peek();
        return null;
    }
    @SubscribeEvent public static void key(InputEvent.Key event){
        if(event.getAction()==org.lwjgl.glfw.GLFW.GLFW_PRESS&&event.getKey()==org.lwjgl.glfw.GLFW.GLFW_KEY_F8){
            var p=current();if(p!=null)Minecraft.getInstance().setScreen(new Sections(p));
        }
    }
    private static Matrix4f transform;
    @SubscribeEvent public static void camera(RenderLevelStageEvent e){
        transform=null;
        if(e.getStage()!=RenderLevelStageEvent.Stage.AFTER_LEVEL)return;
        var p=current();if(p==null)return;
        var eye=e.getCamera().getPosition();
        transform=new Matrix4f(e.getProjectionMatrix()).mul(e.getModelViewMatrix()).translate((float)(p.x()+.5-eye.x),(float)(p.y()+.5-eye.y),(float)(p.z()+.5-eye.z));
    }
    @SubscribeEvent public static void draw(RenderGuiEvent.Post event){
        var p=current();if(p==null||transform==null)return;
        var g=event.getGuiGraphics();var mc=Minecraft.getInstance();var font=mc.font;
        var batch=new Ink(g);var point=new Vector4f();
        for(int dz=-R;dz<=R;dz++)for(int dx=-R;dx<=R;dx++)for(int dy=-DOWN;dy<=R;dy++){
            int c=p.cell(dx,dy,dz);
            boolean unknown=c==UNKNOWN&&dy==0;
            if(c<ORE&&!unknown)continue;
            transform.transform(point.set(dx,dy,dz,1));
            if(point.w<=.1||Math.abs(point.x)>point.w||Math.abs(point.y)>point.w)continue;
            float u=(1+point.x/point.w)*g.guiWidth()/2,v=(1-point.y/point.w)*g.guiHeight()/2;
            batch.rect(u-1,v-1,u+1,v+1,unknown?0xffba80ff:dy< -R?0xbaff5353:0xdc55ff93);
        }
        box(batch,R+.5f,0xc0ffffff);box(batch,.5f,0xffffda44);batch.end();
        int y=g.guiHeight()-94;
        g.fill(4,y-3,g.guiWidth()-4,y+43,0xc0101923);
        g.drawString(font,font.plainSubstrByWidth(summary,g.guiWidth()-16),8,y,0xffffff);
        g.drawString(font,"Удар "+p.x()+" / "+p.y()+" / "+p.z()+"   Y "+(p.y()-R)+"…"+(p.y()+R)+"  ·  F8: срезы",8,y+11,0xffdb65);
        g.drawString(font,"§aПроба ±10   §cНиже до −32   §dНет данных   §fГраница",8,y+22,0xffffff);
        g.drawString(font,p.column(),8,y+33,0xffffff);
    }
    private static void box(Ink ink,float r,int color){
        var corners=new Vector4f[8];
        for(int i=0;i<8;i++)corners[i]=transform.transform(new Vector4f((i&1)==0?-r:r,(i&2)==0?-r:r,(i&4)==0?-r:r,1));
        for(int i=0;i<8;i++)for(int bit=1;bit<=4;bit*=2)if((i&bit)==0){
            var a=new Vector4f(corners[i]);var b=new Vector4f(corners[i|bit]);
            if(a.w<.05f&&b.w<.05f)continue;
            if(a.w<.05f)a.lerp(b,(.05f-a.w)/(b.w-a.w));
            if(b.w<.05f)b.lerp(a,(.05f-b.w)/(a.w-b.w));
            ink.line((1+a.x/a.w)*ink.w/2,(1-a.y/a.w)*ink.h/2,(1+b.x/b.w)*ink.w/2,(1-b.y/b.w)*ink.h/2,color);
        }
    }
}
