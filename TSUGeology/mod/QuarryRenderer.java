package tsu.geology.mod;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;

@EventBusSubscriber(modid="tsugeology",value=Dist.CLIENT)
public final class QuarryRenderer implements BlockEntityRenderer<Quarry> {
    private static ModelResourceLocation model(String id){return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath("tsugeology","block/rkk_"+id));}
    private static final ModelResourceLocation BEAM=model("beam"),ROTOR=model("rotor"),BUCKET=model("bucket"),FILL=model("fill");
    private static final ModelResourceLocation HOUSE=model("house"),JACK=model("jack"),SLEEVE=model("sleeve"),ROD=model("rod");
    @SubscribeEvent public static void register(ModelEvent.RegisterAdditional e){for(var m:new ModelResourceLocation[]{BEAM,ROTOR,BUCKET,FILL,HOUSE,JACK,SLEEVE,ROD})e.register(m);}
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers e){e.registerBlockEntityRenderer(Quarry.type.get(),ctx->new QuarryRenderer());}
    public int getViewDistance(){return 192;}
    public boolean shouldRenderOffScreen(Quarry q){return true;}
    public AABB getRenderBoundingBox(Quarry q){return new AABB(q.getBlockPos()).inflate(38,0,38).expandTowards(0,-386,0).expandTowards(0,18,0);}
    private record Pose(double x,double y,double z,float tilt){
        static Pose at(QuarryDrive d,int phase,int x,int z,int depth){
            double y=-depth-.45,home=d.q.ek()?(d.sockets?4.4:5.21):2.85;
            double axis=Sweep.axis(d.profile().radius(depth),x,z),sin=Math.sin(axis),cos=Math.cos(axis);
            double reach=x*sin+z*cos,u=-sin*reach,v=cos*reach;
            return switch(phase){
                case QuarryDrive.EXTEND->new Pose(u,y+1.6,v,-32);
                case QuarryDrive.LIFT->new Pose(u,y+1.6,v,35);
                case QuarryDrive.RETURN->new Pose(0,home,.05,35);
                case QuarryDrive.TIP->new Pose(0,home,.05,-95);
                case QuarryDrive.LOWER->new Pose(u,y,v,-28);
                case QuarryDrive.PULL->new Pose(u,y,v,8);
                default->new Pose(0,home,.05,0);
            };
        }
    }
    private static void link(PoseStack pose,java.util.function.Consumer<ModelResourceLocation> draw,double y,double z,double dy,double dz,float width){
        pose.pushPose();pose.translate(0,y,z);pose.mulPose(Axis.XP.rotation((float)-Math.atan2(dy,dz)));
        // Fixed two-metre sections; the last section slides inside the preceding sleeve.
        double length=Math.hypot(dy,dz);int count=Math.max(1,(int)Math.ceil((length-.25)/1.75));
        for(int i=0;i<count;i++){
            float w=width*(1-.42f*i/count);
            pose.pushPose();pose.translate(0,0,i==count-1?Math.max(0,length-2):i*1.75);
            pose.scale(w,w,2);pose.translate(-.5,-.5,0);draw.accept(i==count-1?ROD:SLEEVE);pose.popPose();
        }
        pose.popPose();
    }
    private static void bucket(QuarryDrive d,float t,PoseStack pose,java.util.function.Consumer<ModelResourceLocation> draw){
        var a=Pose.at(d,d.oldPhase,d.oldX,d.oldZ,d.oldDepth);var b=Pose.at(d,d.phase,d.x,d.z,d.armDepth);
        double x=a.x+(b.x-a.x)*t,y=a.y+(b.y-a.y)*t,z=a.z+(b.z-a.z)*t;
        double reach=Math.hypot(x,z),joint=Math.max(.6,reach*.52),base=d.q.ek()?(d.sockets?3:3.81):1.1,high=Math.max(base+3.9+reach*.16,y+2.5);
        pose.pushPose();pose.mulPose(Axis.YP.rotation((float)Math.atan2(x,z)));
        link(pose,draw,base,0,high-base,joint,1);link(pose,draw,high,joint,y+.4-high,reach-joint,.68f);
        pose.translate(0,y,reach);pose.mulPose(Axis.XP.rotationDegrees(a.tilt+(b.tilt-a.tilt)*t));
        pose.translate(-.5,-.5,-.5);draw.accept(BUCKET);
        float amount=(d.oldLoad+(d.load-d.oldLoad)*t)/8f;
        if(amount>0){pose.translate(0,.15*(1-amount),0);pose.scale(1,amount,1);draw.accept(FILL);}
        pose.popPose();
    }
    public void render(Quarry q,float partial,PoseStack pose,MultiBufferSource out,int light,int overlay){
        var d=q.drive;var level=q.getLevel();if(level==null||!q.large()&&!d.running&&d.layer==0&&d.index==0&&!d.preview)return;
        var mc=Minecraft.getInstance();var renderer=mc.getBlockRenderer().getModelRenderer();var buffer=out.getBuffer(RenderType.solid());
        java.util.function.Consumer<ModelResourceLocation> draw=id->renderer.renderModel(pose.last(),buffer,q.getBlockState(),mc.getModelManager().getModel(id),1,1,1,light,overlay);
        pose.pushPose();pose.translate(.5,0,.5);pose.mulPose(Axis.YP.rotationDegrees(-q.front().toYRot()));if(q.large()){
            float travel=Math.clamp((level.getGameTime()-d.jackChanged+partial)/14f,0f,1f);
            if(!d.deployed)travel=1-travel;
            float outwards=Math.min(1,travel*2),down=Math.max(0,travel*2-1);
            pose.pushPose();pose.translate(-1.5,(d.sockets?.19:1)*down,-.5);pose.scale(2,2,2);draw.accept(HOUSE);pose.popPose();
            if(travel>0)for(int side=-1;side<=1;side+=2)for(int row=0;row<=3;row+=3){
                pose.pushPose();pose.translate(-1+side*(2.5+outwards),(d.sockets?0:1)-down,row-.5);draw.accept(JACK);pose.popPose();
            }
        }
        pose.translate(0,0,q.large()?3.5:1.5);
        float t=Math.clamp((level.getGameTime()-d.received+partial)/(float)d.span,0f,1f);
        if(d.visible==WorkHead.BUCKET&&(!q.ek()||d.deployed)){
            pose.pushPose();pose.translate(0,0,-.5);bucket(d,t,pose,draw);pose.popPose();
        }
        else if(d.visible==WorkHead.ROTOR&&(q.rk()?d.deployed:d.running||d.layer>0||d.index>0)){
            var from=Pit.arc(d.oldX,d.oldZ);var to=Pit.arc(d.x,d.z);
            double angle=from.angle()+(to.angle()-from.angle())*t;
            double reach=from.reach()+(to.reach()-from.reach())*t;
            double pivot=q.rk()?(d.sockets?3.45:4.26):1.45,y=(q.rk()?.15:-.15)-d.oldDepth-(d.armDepth-d.oldDepth)*t;
            pose.pushPose();pose.translate(0,0,-.5);pose.mulPose(Axis.YP.rotation((float)-angle));
            link(pose,draw,pivot,0,y-pivot,reach,q.rk()?1.1f:.75f);
            pose.translate(0,y,reach);pose.mulPose(Axis.XP.rotationDegrees(d.running&&d.status==1?((level.getGameTime()%24)+partial)*15:0));
            float size=q.rk()?2.3f:1.7f;pose.scale(size,size,size);pose.translate(-.5,-.5,-.5);draw.accept(ROTOR);pose.popPose();
        }
        if(d.preview){
            var lines=out.getBuffer(RenderType.lines());
            int last=Math.max(0,q.getBlockPos().getY()-1-d.floor);
            // Project the buried contour onto the surface so terrain does not hide it.
            for(int n=0;n<2;n++){
                int r=d.profile().radius(n==0?0:last);
                double h=n==0?.08:.32;
                for(int i=0;i<Pit.area(r);i++){
                    var c=Pit.cell(r,0,i);if(c.ring()!=r&&c.forward()!=1)continue;
                    double x=-c.right(),z=c.forward()-.5;
                    LevelRenderer.renderLineBox(pose,lines,x-.48,h,z-.48,x+.48,h+.14,z+.48,n==0?.2f:1,n==0?1:.65f,n==0?.75f:.12f,1);
                }
            }
        }
        pose.popPose();
    }
}
