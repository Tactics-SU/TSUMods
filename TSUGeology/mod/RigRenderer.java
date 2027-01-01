package tsu.geology.mod;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;

@EventBusSubscriber(modid="tsugeology",value=Dist.CLIENT)
public final class RigRenderer implements BlockEntityRenderer<Rig> {
    static ModelResourceLocation model(String id){return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath("tsugeology","block/rb_"+id));}
    static final ModelResourceLocation SHAFT=model("shaft"),HEAD=model("head");
    @SubscribeEvent public static void register(ModelEvent.RegisterAdditional e){e.register(SHAFT);e.register(HEAD);}
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers e){e.registerBlockEntityRenderer(Rig.type.get(),ctx->new RigRenderer());}
    public AABB getRenderBoundingBox(Rig rig){return new AABB(rig.getBlockPos()).expandTowards(0,3,0);}
    public void render(Rig rig,float partial,PoseStack pose,MultiBufferSource out,int light,int overlay){
        var level=rig.getLevel();var p=rig.getBlockPos();
        if(level==null||!level.getBlockState(p.above()).is(Rig.part(4))||!level.getBlockState(p.above(2)).is(Rig.part(4))||!level.getBlockState(p.above(3)).is(Rig.part(5)))return;
        var mc=Minecraft.getInstance();var renderer=mc.getBlockRenderer().getModelRenderer();var buffer=out.getBuffer(RenderType.solid());
        float phase=rig.getBlockState().getValue(BlockStateProperties.LIT)?(level.getGameTime()%60+partial)/60f:0;
        light=LevelRenderer.getLightColor(level,p.above());
        pose.pushPose();pose.translate(.5,0,.5);pose.mulPose(Axis.YP.rotationDegrees(-RigLayout.front(rig.getBlockState()).toYRot()));pose.translate(-.5,0,-.5);
        pose.pushPose();pose.translate(.5,1,.5);pose.mulPose(Axis.YP.rotationDegrees(phase*1440));pose.translate(-.5,0,-.5);
        renderer.renderModel(pose.last(),buffer,rig.getBlockState(),mc.getModelManager().getModel(SHAFT),1,1,1,light,overlay);pose.popPose();
        pose.pushPose();pose.translate(0,2.4-1.2*Math.min(phase/.8,(1-phase)/.2),0);
        renderer.renderModel(pose.last(),buffer,rig.getBlockState(),mc.getModelManager().getModel(HEAD),1,1,1,light,overlay);pose.popPose();
        pose.popPose();
    }
}
