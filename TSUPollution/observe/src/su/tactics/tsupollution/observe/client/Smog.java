package su.tactics.tsupollution.observe.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.*;
import net.minecraft.core.particles.SimpleParticleType;

final class Smog extends TextureSheetParticle {
    float density;
    static ParticleProvider<SimpleParticleType> provider(SpriteSet sprites) {
        return (type,world,x,y,z,vx,vy,vz)->new Smog(world,x,y,z,sprites);
    }
    private Smog(ClientLevel world,double x,double y,double z,SpriteSet sprites) {
        super(world,x,y,z);
        pickSprite(sprites);hasPhysics=false;friction=1;gravity=0;
        xd=.012+random.nextDouble()*.022;yd=random.nextDouble()*.012;zd=random.nextGaussian()*.008;
        quadSize=6+random.nextFloat()*7;setSize(quadSize*2,quadSize*2);
        lifetime=80+random.nextInt(61);
        float c=.44f+.13f*random.nextFloat();setColor(c,c*.87f,c*.7f);setAlpha(0);
    }
    @Override public ParticleRenderType getRenderType(){return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;}
    @Override public void tick(){
        super.tick();
        float phase=(float)age/lifetime;
        setAlpha(SmogContrast.opacity(.76f*density*(float)Math.sin(Math.PI*phase)));
    }
}
