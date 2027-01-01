package tsu.geology.mod;

import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value="tsugeology",dist=Dist.CLIENT)
public final class ShakerEffects {
    private final ModConfigSpec.BooleanValue shake;
    private Impact camera=new Impact();
    private Vec3 soundAt;
    private double nearestGain;
    public ShakerEffects(ModContainer container){
        var builder=new ModConfigSpec.Builder();
        shake=builder.translation("tsugeology.configuration.cameraShake").define("cameraShake",true);
        container.registerConfig(ModConfig.Type.CLIENT,builder.build());
        container.registerExtensionPoint(IConfigScreenFactory.class,ConfigurationScreen::new);
        GS.clientImpact=this::strike;
        NeoForge.EVENT_BUS.addListener(this::angles);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientTickEvent.Post e)->playHit());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e)->reset());
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.level.LevelEvent.Unload e)->{
            if(e.getLevel().isClientSide())reset();
        });
    }
    private void reset(){camera=new Impact();soundAt=null;nearestGain=0;}
    private void playHit(){
        var level=Minecraft.getInstance().level;var p=soundAt;
        soundAt=null;nearestGain=0;
        if(level==null||p==null)return;
        level.playLocalSound(p.x,p.y,p.z,SoundEvents.MACE_SMASH_GROUND_HEAVY,SoundSource.BLOCKS,.64f,.65f,false);
        level.playLocalSound(p.x,p.y,p.z,SoundEvents.PISTON_CONTRACT,SoundSource.BLOCKS,.34f,.78f,false);
    }
    private void strike(GS gs){
        var mc=Minecraft.getInstance();var level=mc.level;
        if(level==null||level!=gs.getLevel())return;
        var origin=gs.getBlockPos().below();var p=Vec3.atCenterOf(origin);
        double gain=Impact.gain(mc.gameRenderer.getMainCamera().getPosition().distanceTo(p));
        if(gain<=0)return;
        long tick=level.getGameTime();
        if(shake.get())camera.strike(tick,gain);
        // A distant inaudible station must not mask a simultaneous strike next to the player.
        if(gain>nearestGain){nearestGain=gain;soundAt=p;}
        var floor=level.getBlockState(origin.below());
        var dust=new BlockParticleOption(ParticleTypes.BLOCK,floor.isAir()?Blocks.STONE.defaultBlockState():floor);
        for(int i=0;i<16;i++){
            double a=(i+level.random.nextDouble())*Math.PI/8,x=Math.cos(a),z=Math.sin(a);
            double r=1.54/Math.max(Math.abs(x),Math.abs(z));
            level.addParticle(dust,p.x+x*r,origin.getY()+.12,p.z+z*r,.12*x,.18,.12*z);
        }
        if(FieldTrace.enabled)FieldTrace.log("client impact pos={} tick={} shake={}",origin,tick,shake.get());
    }
    private void angles(ViewportEvent.ComputeCameraAngles e){
        var level=Minecraft.getInstance().level;if(level==null||!shake.get())return;
        double now=level.getGameTime()+e.getPartialTick(),power=camera.amplitude(now);
        if(power<=0)return;
        double phase=camera.phase(now);
        e.setPitch(e.getPitch()+(float)(.86*power*Math.cos(phase)));
        e.setRoll(e.getRoll()+(float)(.32*power*Math.sin(.82*phase)));
    }
}
