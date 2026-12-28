package tsu.geology.mod;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;

/** A batch of GUI quads. Finish before drawing text or switching buffers. */
final class Ink {
    final int w,h;
    private final Matrix4f pose;
    private final VertexConsumer out;
    Ink(GuiGraphics g){w=g.guiWidth();h=g.guiHeight();pose=g.pose().last().pose();out=Minecraft.getInstance().renderBuffers().bufferSource().getBuffer(RenderType.gui());}
    private void vertex(float x,float y,int c){out.addVertex(pose,x,y,0).setColor(c);}
    void rect(float l,float t,float r,float b,int c){vertex(l,t,c);vertex(l,b,c);vertex(r,b,c);vertex(r,t,c);}
    void line(float x,float y,float u,float v,int c){
        double length=Math.hypot(u-x,v-y);if(length<.01)return;
        float a=(float)((y-v)*.65/length),b=(float)((u-x)*.65/length);
        vertex(x-a,y-b,c);vertex(x+a,y+b,c);vertex(u+a,v+b,c);vertex(u-a,v-b,c);
    }
    void end(){Minecraft.getInstance().renderBuffers().bufferSource().endBatch(RenderType.gui());}
}
