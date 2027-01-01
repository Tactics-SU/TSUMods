package su.tactics.tsupollution.observe.client;

import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FogType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import su.tactics.tsupollution.observe.Cloud;
import static su.tactics.tsupollution.observe.AirDisplay.*;

public final class Atmosphere {
    private static ClientPacketListener session;
    private static MapFrame frame;
    private static int ttl;
    private static final AirGrid grid=new AirGrid();
    private static final ArrayList<Particle> live=new ArrayList<>();
    private static float haze;
    private static boolean matches(String dimension) {
        var mc=Minecraft.getInstance();
        return session!=null && mc.getConnection()==session && mc.level!=null
                && dimension.equals(mc.level.dimension().location().toString());
    }
    static MapFrame frame(){return frame!=null && matches(frame.dimension())?frame:null;}
    static void install() {
        NeoForge.EVENT_BUS.register(Atmosphere.class);
        Cloud.receiveWith((next,ctx)->{
            if(session!=ctx.listener() || !matches(next.dimension()))return;
            if(frame!=null && !frame.dimension().equals(next.dimension()))clear();
            if(frame!=null && next.step()<=frame.step())return;
            if(frame==null)LogUtils.getLogger().info("TSUP_MAP first dedicated-compatible cloud received");
            frame=new MapFrame(next);grid.accept(next);ttl=140;
        });
    }
    private static void removeClouds(){AirPrefs.trim(live,0,Particle::remove);}
    static void apply(AirPrefs settings){
        AirPrefs.trim(live,settings.budget(),Particle::remove);
        if(!settings.haze() || settings.intensity()==0)haze=0;
    }
    private static void clear(){frame=null;ttl=0;haze=0;grid.clear();removeClouds();}
    @SubscribeEvent public static void login(ClientPlayerNetworkEvent.LoggingIn e){clear();session=e.getPlayer().connection;}
    @SubscribeEvent public static void clone(ClientPlayerNetworkEvent.Clone e){clear();session=e.getNewPlayer().connection;}
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e){clear();session=null;}
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if(frame==null)return;
        var mc=Minecraft.getInstance();
        if(frame()==null){clear();return;}
        if(mc.isPaused())return;
        if(--ttl<=0){clear();return;}
        var settings=AirPrefs.read();
        int cap=settings.budget();
        if(cap>0)live.removeIf(p->!p.isAlive());
        apply(settings);
        if(cap==0 && (!settings.haze() || settings.intensity()==0))return;
        grid.tick();
        var eye=mc.gameRenderer.getMainCamera().getPosition();
        double intensity=settings.intensity();
        if(settings.haze()){
            float target=(float)Math.min(1,intensity*AirGrid.strength(grid.sample(eye.x,eye.z)));
            haze+=(target-haze)*.18f;
        }
        if(cap==0)return;
        SmogContrast.refresh();
        var cells=frame.tiles();
        if(cells.isEmpty())return;
        var level=mc.level;var rand=level.random;
        // Bounded sampling even at 625 polluted chunks. Never query server height or production Y.
        for(int i=0,added=0;i<Math.min(16,cells.size()) && added<4 && live.size()<cap;i++) {
            var c=cells.get(rand.nextInt(cells.size()));
            double x=c.x()*16+rand.nextDouble()*16,z=c.z()*16+rand.nextDouble()*16;
            double dx=x-eye.x,dz=z-eye.z;
            if(dx*dx+dz*dz>160*160 || !level.hasChunk(c.x(),c.z()))continue;
            double concentration=grid.sample(x,z);
            if(rand.nextDouble()>=Math.min(1,AirGrid.coverage(concentration)*intensity)*.55)continue;
            double weight=Math.min(1,AirGrid.strength(concentration)*intensity);
            int ground=level.getHeight(Heightmap.Types.MOTION_BLOCKING,(int)Math.floor(x),(int)Math.floor(z));
            if(ground<=level.getMinBuildHeight())continue;
            var puff=mc.particleEngine.createParticle(SMOG.get(),x,ground+5+rand.nextDouble()*13,z,0,0,0);
            if(puff instanceof Smog s){s.density=(float)weight;live.add(s);added++;}
        }
    }
    private static boolean normal(Camera camera){
        if(haze<.001f || frame()==null || camera.getFluidInCamera()!=FogType.NONE)return false;
        return !(camera.getEntity() instanceof LivingEntity e) ||
                (!e.hasEffect(MobEffects.BLINDNESS) && !e.hasEffect(MobEffects.DARKNESS));
    }
    @SubscribeEvent public static void fog(ViewportEvent.RenderFog e) {
        if(e.getMode()!=FogRenderer.FogMode.FOG_TERRAIN || e.getType()!=FogType.NONE || !normal(e.getCamera()))return;
        e.setNearPlaneDistance(e.getNearPlaneDistance()*(1-.89f*haze));
        e.setFarPlaneDistance(e.getFarPlaneDistance()*(1-.72f*haze));
        e.setCanceled(true);
    }
    @SubscribeEvent public static void tint(ViewportEvent.ComputeFogColor e) {
        if(!normal(e.getCamera()))return;
        float gray=(e.getRed()+e.getGreen()+e.getBlue())/3, a=.78f*haze;
        e.setRed(e.getRed()+(gray*.96f-e.getRed())*a);
        e.setGreen(e.getGreen()+(gray*.82f-e.getGreen())*a);
        e.setBlue(e.getBlue()+(gray*.65f-e.getBlue())*a);
    }
    private Atmosphere() {}
}
