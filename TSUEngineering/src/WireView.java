package su.tactics.engineering;

import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;

@EventBusSubscriber(modid="tsuengineering",value=Dist.CLIENT)
public final class WireView implements BlockEntityRenderer<Socket> {
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers e){
        e.registerBlockEntityRenderer(Parts.SOCKET.get(),ctx->new WireView());
    }
    public AABB getRenderBoundingBox(Socket s){return new AABB(s.getBlockPos()).inflate(26);}
    public void render(Socket s,float partial,PoseStack pose,MultiBufferSource out,int light,int overlay){
        for(var p:s.links){
            if(p.compareTo(s.getBlockPos())<0)continue;
            var span=Span.between(s,Span.socket(s.getLevel(),p));
            if(span!=null)draw(pose,out,span,Vec3.atLowerCornerOf(s.getBlockPos()),span.clear(s.getLevel())?0x2798af:0xff5338);
        }
    }
    static void draw(PoseStack pose,MultiBufferSource out,Span span,Vec3 origin,int rgb){
        var buffer=out.getBuffer(RenderType.lines());
        var last=pose.last();
        var points=span.points();
        for(int i=1;i<points.size();i++){
            var a=points.get(i-1);
            var b=points.get(i);
            var d=b.subtract(a).normalize();
            for(int j=i-1;j<=i;j++){
                var p=points.get(j);
                buffer.addVertex(last.pose(),(float)(p.x-origin.x),(float)(p.y-origin.y),(float)(p.z-origin.z))
                    .setColor(0xff000000|rgb).setNormal(last,(float)d.x,(float)d.y,(float)d.z);
            }
        }
    }
    private static void highlight(Minecraft mc,RenderLevelStageEvent e,Socket root){
        var out=mc.renderBuffers().bufferSource();
        var seen=new java.util.HashSet<Socket>();
        var queue=new java.util.ArrayDeque<Socket>();
        queue.add(root);seen.add(root);
        while(!queue.isEmpty() && seen.size()<=256){
            var s=queue.remove();
            for(var p:s.links){
                var next=Span.socket(mc.level,p);
                if(next==null||seen.contains(next))continue;
                var span=Span.between(s,next);
                if(span==null)continue;
                boolean clear=span.clear(mc.level);
                draw(e.getPoseStack(),out,span,e.getCamera().getPosition(),clear?0xffdc4f:0xff3636);
                if(clear){seen.add(next);queue.add(next);}
            }
        }
        out.endBatch(RenderType.lines());
    }
    @SubscribeEvent public static void preview(RenderLevelStageEvent e){
        if(e.getStage()!=RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES)return;
        var mc=Minecraft.getInstance();
        if(mc.player==null || !(mc.hitResult instanceof BlockHitResult hit))return;
        for(var stack:mc.player.getHandSlots()){
            if(!(stack.getItem() instanceof Reel))continue;
            var pos=Reel.start(mc.level,stack);
            if(pos==null){
                var root=Span.socket(mc.level,hit.getBlockPos());
                if(root!=null)highlight(mc,e,root);
                continue;
            }
            var a=Span.socket(mc.level,pos);
            var b=Span.socket(mc.level,hit.getBlockPos());
            var span=Span.between(a,b);
            if(span==null)continue;
            var out=mc.renderBuffers().bufferSource();
            boolean ok=a!=null && b!=null && !a.links.contains(b.getBlockPos()) &&
                a.links.size()<a.capacity() && b.links.size()<b.capacity() && span.clear(mc.level) &&
                (mc.player.getAbilities().instabuild||stack.getCount()>=span.cost());
            draw(e.getPoseStack(),out,span,e.getCamera().getPosition(),mc.player.isShiftKeyDown()?0xffad29:ok?0x5effad:0xff3636);
            out.endBatch(RenderType.lines());
            mc.gui.setOverlayMessage(Reel.message("preview",span.cost(),stack.getCount()),false);
            return;
        }
    }
}
