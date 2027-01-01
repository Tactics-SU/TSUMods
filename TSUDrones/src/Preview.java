package su.tactics.drones;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;

@EventBusSubscriber(modid=TSUDrones.ID,value=Dist.CLIENT)
final class Preview {
    private static Scene last,current;
    private static long received;
    static {
        Scene.sink=s->{ last=current; current=s; received=System.nanoTime(); };
    }
    @SubscribeEvent static void logout(ClientPlayerNetworkEvent.LoggingOut event) { last=current=null; }

    private static void block(Minecraft mc,PoseStack pose,MultiBufferSource out,BlockState state,float scale) {
        pose.pushPose();
        pose.scale(scale,scale,scale);
        pose.translate(-.5,-.5,-.5);
        mc.getBlockRenderer().renderSingleBlock(state,pose,out,LightTexture.FULL_BRIGHT,OverlayTexture.NO_OVERLAY);
        pose.popPose();
    }

    @SubscribeEvent static void render(RenderLevelStageEvent e) {
        if (e.getStage()!=RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        var mc=Minecraft.getInstance();
        if (current==null || mc.level==null || !mc.level.dimension().location().equals(current.dimension())) return;
        double age=(System.nanoTime()-received)*1e-9;
        if (age>2) { last=current=null; return; }
        var cam=e.getCamera().getPosition();
        var out=mc.renderBuffers().bufferSource();
        var pose=e.getPoseStack();
        pose.pushPose();
        pose.translate(-cam.x,-cam.y,-cam.z);
        for (var c:current.ghosts()) {
            if (!mc.level.hasChunkAt(c.pos())) continue;
            var here=mc.level.getBlockState(c.pos());
            if (here==c.state()) continue;
            boolean air=here.isAir();
            LevelRenderer.renderLineBox(pose,out.getBuffer(RenderType.lines()),new AABB(c.pos()).inflate(.006),
                air?.1f:1f,air?.85f:.2f,air?1f:.1f,.8f);
        }
        for (var c:current.ghosts()) {
            if (!mc.level.hasChunkAt(c.pos()) || !mc.level.getBlockState(c.pos()).isAir()) continue;
            pose.pushPose();
            var center=c.pos().getCenter();
            pose.translate(center.x,center.y,center.z);
            block(mc,pose,out,c.state(),.48f);
            pose.popPose();
        }
        var item=new ItemStack(TSUDrones.DRONE.get());
        for (var d:current.drones()) {
            Vec3 pos=d.pos();
            if (last!=null && last.dimension().equals(current.dimension()))
                for (var prev:last.drones()) if (prev.index()==d.index() && prev.pos().distanceToSqr(pos)<100)
                    pos=prev.pos().lerp(pos,Math.min(1,age*5));
            pose.pushPose();
            pose.translate(pos.x,pos.y,pos.z);
            if (d.cargo()!=null) {
                pose.translate(0,-.25,0);
                block(mc,pose,out,d.cargo(),.24f);
                pose.translate(0,.25,0);
            }
            pose.mulPose(Axis.YP.rotationDegrees((float)((mc.level.getGameTime()+age*20)%360)*3));
            mc.getItemRenderer().renderStatic(item,ItemDisplayContext.FIXED,LightTexture.FULL_BRIGHT,
                OverlayTexture.NO_OVERLAY,pose,out,mc.level,d.index());
            pose.popPose();
        }
        pose.popPose();
        out.endBatch();
    }
}
