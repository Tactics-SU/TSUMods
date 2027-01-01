package su.tactics.multiblocks.client;

import net.minecraft.world.phys.Vec3;

/** Camera state belongs to one open diagram, not to the recipe or world. */
final class PreviewCamera {
    static final int WIDTH=124, HEIGHT=84;
    float yaw, pitch;
    int panX,panY;
    double zoom;

    PreviewCamera(){reset();}

    void rotate(int dx,int dy){
        yaw+=dx;
        pitch+=dy;
    }

    void preset(int view){
        reset();
        pitch=view==2?90:0;
        yaw=view==1?90:0;
    }
    Vec3 ray(int x,int y,float z,float size,Vec3 center){
        var v=new org.joml.Vector3f((x-62-panX)/size,(42+panY-y)/size,z/size)
            .rotateX((float)Math.toRadians(-pitch)).rotateY((float)Math.toRadians(-yaw));
        return center.add(v.x,v.y,-v.z);
    }
    void reset(){
        panX=panY=0;
        yaw=35;
        pitch=24;
        zoom=1;
    }

    boolean scroll(double x,double y,double delta){
        if(x<0 || x>=WIDTH || y<0 || y>=HEIGHT || delta==0 || !Double.isFinite(delta)) return false;
        zoom=Math.clamp(zoom*Math.pow(1.2,delta),0.5,4.0);
        // Even at a limit, keep the wheel from turning the recipe page.
        return true;
    }
}
