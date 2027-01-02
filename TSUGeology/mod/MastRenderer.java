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

/** Stationary world and inventory models include the arm. Only the powered post needs a renderer. */
@EventBusSubscriber(modid="tsugeology",value=Dist.CLIENT)
public final class MastRenderer implements BlockEntityRenderer<GS> {
    private static final ModelResourceLocation ARM=ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath("tsugeology","block/gs_mast_rotor"));
    private static final ModelResourceLocation PLATE=ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath("tsugeology","block/gs_shaker_plate"));
    private static ModelResourceLocation part(String id){return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath("tsugeology","block/"+id));}
    private static final ModelResourceLocation[] HEAD={ARM,ARM,part("em_loop"),part("gr_mass"),part("seis_ram")};
    @SubscribeEvent public static void model(ModelEvent.RegisterAdditional e){for(int i=1;i<HEAD.length;i++)e.register(HEAD[i]);e.register(PLATE);}
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers e){e.registerBlockEntityRenderer(GS.type.get(),ctx->new MastRenderer());}
    public AABB getRenderBoundingBox(GS gs){return new AABB(gs.getBlockPos()).expandTowards(0,2,0).inflate(.25,0,.25);}
    public void render(GS gs,float partial,PoseStack pose,MultiBufferSource out,int light,int overlay){
        var level=gs.getLevel();if(level==null||!gs.getBlockState().getValue(BlockStateProperties.LIT))return;
        var pos=gs.getBlockPos().above(2);var state=level.getBlockState(pos);
        if(!(state.getBlock() instanceof GS.Mast)||!state.getValue(BlockStateProperties.LIT))return;
        var mc=Minecraft.getInstance();
        // The shaker is enclosed by eight frames. Its moving collar rides above them.
        var base=gs.getBlockPos().below();var shaker=level.getBlockState(base);
        int kind=gs.getBlockState().getValue(FieldMachine.KIND);if(kind<1||kind>4)return;
        if(kind==4&&shaker.is(GS.parts.get(1).get())){
            double age=gs.impactTick<0?-1:level.getGameTime()-gs.impactTick+partial;
            pose.pushPose();pose.translate(0,Impact.lift(age),0);
            mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(),out.getBuffer(RenderType.solid()),shaker,
                mc.getModelManager().getModel(PLATE),1,1,1,light,overlay);
            pose.popPose();
        }
        float phase=(level.getGameTime()%80+partial)*4.5f;
        pose.pushPose();pose.translate(.5,2,.5);
        switch(kind){
            case 1->pose.mulPose(Axis.YP.rotationDegrees(phase));
            case 2->pose.mulPose(Axis.YP.rotationDegrees(45*(float)Math.sin(Math.toRadians(phase*2))));
            case 3->pose.translate(0,.08*Math.sin(Math.toRadians(phase)),0);
            case 4->pose.translate(0,Impact.lift(gs.impactTick<0?-1:level.getGameTime()-gs.impactTick+partial)*2,0);
        }
        pose.translate(-.5,0,-.5);
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(),out.getBuffer(RenderType.solid()),state,
            mc.getModelManager().getModel(HEAD[kind]),1,1,1,LevelRenderer.getLightColor(level,pos),overlay);
        pose.popPose();
    }
}
