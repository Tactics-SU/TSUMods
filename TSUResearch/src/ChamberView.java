package su.tactics.research;

import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;

/** One renderer on the controller. Rigs are ordinary blocks, including the old mechanical module. */
@EventBusSubscriber(modid="tsuresearch",value=Dist.CLIENT)
public final class ChamberView implements BlockEntityRenderer<Laboratory.Lab> {
    private static final ResourceLocation WHITE=ResourceLocation.parse("tsuresearch:textures/entity/rig_white.png");
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(Laboratory.TYPE.get(),context->new ChamberView());
        event.registerBlockEntityRenderer(Laboratory.CENTER.get(),context->new CoreView());
    }
    @Override public AABB getRenderBoundingBox(Laboratory.Lab lab) {
        return new AABB(lab.getBlockPos()).inflate(2);
    }
    @Override public void render(Laboratory.Lab lab,float partial,PoseStack pose,MultiBufferSource out,int light,int overlay) {
        if(!(lab instanceof Laboratory.Mechanical machine)) return;
        var level=lab.getLevel();
        var state=lab.getBlockState();
        if(level==null || !(state.getBlock() instanceof Controller)) return;
        var origin=lab.getBlockPos();
        boolean running=machine.display.camera()==2;
        float t=(float)((machine.phase+(running?level.getGameTime()-machine.started:0))%3600)+(running?partial:0);
        screen(machine.display,state.getValue(HORIZONTAL_FACING),pose,out,light,overlay,t);
        if(machine.display.camera()==0) return;
        var ink=out.getBuffer(RenderType.entityCutout(WHITE));
        var modules=Laboratory.modules();
        for(var cell:Controller.chambers(state)) {
            var pos=Controller.plan(state).world(origin,state.getValue(HORIZONTAL_FACING),cell);
            if(!level.hasChunkAt(pos)) continue;
            int type=modules.indexOf(level.getBlockState(pos).getBlock());
            if(type<0) continue;
            pose.pushPose();
            pose.translate(pos.getX()-origin.getX(),pos.getY()-origin.getY(),pos.getZ()-origin.getZ());
            pose.scale(1f/16,1f/16,1f/16);
            var mesh=new Mesh(pose,ink,light,overlay);
            switch(type) {
                case 0 -> {
                    for(int i=0;i<2;i++) {
                        pose.pushPose();
                        pose.translate(5.5f+i*5,8,8);
                        pose.mulPose(Axis.ZP.rotationDegrees(i==0?t*6:22.5f-t*6));
                        for(int j=0;j<4;j++) {
                            mesh.box(0,0,0,1.1f,5.6f,6,0xff85a8bf,false);
                            pose.mulPose(Axis.ZP.rotationDegrees(45));
                        }
                        mesh.box(0,0,0,3.8f,3.8f,6.1f,0xff334758,false);
                        mesh.box(0,0,0,1.6f,1.6f,6.4f,0xff4ed8f5,running);
                        pose.popPose();
                    }
                }
                case 1 -> {
                    float wave=(float)Math.sin(t*Math.PI/12);
                    mesh.box(8,8+wave*.3f,8,7.4f,1.6f,7.4f,running?0xffff6728:0xff7f4936,running);
                    pose.translate(8,10+wave,8);
                    pose.mulPose(Axis.YP.rotationDegrees(t*2));
                    mesh.box(0,0,0,4,2,3,running?0xffffd477:0xff935638,running);
                }
                case 2 -> {
                    for(int x=4;x<=12;x+=8) mesh.box(x,11,8,2.6f,1.6f,2.6f,0xffc28bff,running);
                    if(running) {
                        for(int i=0;i<=24;i++) {
                            float y=11+(float)(Math.sin(i*Math.PI/24)*Math.sin(i*.65+(int)t)*1.5);
                            mesh.box(4+i/3f,y,8,.52f,1,.52f,0xffb676ff,true);
                            mesh.box(4+i/3f,y,8,.55f,.42f,.55f,0xfff4efff,true);
                        }
                    }
                }
            }
            pose.popPose();
        }
    }

    private static final ResourceLocation[] SCREENS=new ResourceLocation[4];
    static {
        for(int i=0;i<SCREENS.length;i++)
            SCREENS[i]=ResourceLocation.parse("tsuresearch:textures/entity/screen"+i+".png");
    }
    private static void screen(Display state,Direction face,PoseStack pose,MultiBufferSource out,int light,int overlay,float t) {
        var ink=out.getBuffer(RenderType.entityCutout(SCREENS[state.field()]));
        int shade=state.camera()==2 ? 200+(int)(55*Math.cos(t*Math.PI/10)) : 255;
        for(int i=0;i<4;i++) {
            int u=i==0 || i==3 ? 0 : 1, v=i<2?1:0;
            float offset=(2*u-1)*11f/32;
            ink.addVertex(pose.last().pose(),Display.x(face,offset),(27-15*v)/32f,Display.z(face,offset))
                .setColor(shade,shade,shade,255).setUv(u,v).setOverlay(overlay)
                .setLight(state.field()==0?light:LightTexture.FULL_BRIGHT)
                .setNormal(pose.last(),face.getStepX(),0,face.getStepZ());
        }
    }

    private static final class CoreView implements BlockEntityRenderer<Center> {
        @Override public AABB getRenderBoundingBox(Center center) {
            return new AABB(center.getBlockPos()).inflate(3);
        }
        @Override public void render(Center center,float partial,PoseStack pose,MultiBufferSource out,int light,int overlay) {
            var level=center.getLevel();
            var state=center.getBlockState();
            if(level==null || center.visual==Center.DARK || !(state.getBlock() instanceof Terminal)) return;
            var origin=center.getBlockPos();
            float t=level.getGameTime()%3600+partial;
            boolean live=center.visual==Center.ACTIVE;
            boolean warn=center.visual==Center.WARNING;
            int color=warn?0xffff8638:live?0xff61ffdf:0xff579fbe;
            var mesh=new Mesh(pose,out.getBuffer(RenderType.entityCutout(WHITE)),light,overlay);
            for(var cell:Terminal.core(state)) {
                var pos=Terminal.plan(state).world(origin,state.getValue(HORIZONTAL_FACING),cell);
                if(!level.hasChunkAt(pos) || !level.getBlockState(pos).is(Laboratory.SECTION.get())) continue;
                pose.pushPose();
                pose.translate(pos.getX()-origin.getX()+.5,pos.getY()-origin.getY()+.5,pos.getZ()-origin.getZ()+.5);
                pose.scale(1f/16,1f/16,1f/16);
                // Sweep once across the entire two-storey core, not once per section.
                float y=(t%40)*.8f-8-16*(cell.at().getY()-1);
                if(live && Math.abs(y)<7) mesh.box(0,y,0,13,.5f,13,0xffcbfff1,true);
                pose.mulPose(Axis.YP.rotationDegrees(t*(live?3:1)));
                pose.mulPose(Axis.ZP.rotationDegrees(45));
                mesh.box(0,0,0,6,6,6,color,!warn || t%20<10);
                for(int i=0;i<4;i++) {
                    mesh.box(0,5,0,11,.6f,.6f,color,live);
                    pose.mulPose(Axis.ZP.rotationDegrees(90));
                }
                pose.popPose();
            }
        }
    }

    private record Mesh(PoseStack pose,VertexConsumer out,int light,int overlay) {
        // Counterclockwise winding viewed from outside. No world writes or per-frame packets.
        void box(float x,float y,float z,float w,float h,float d,int rgb,boolean glow) {
            var top=pose.last();
            int packed=glow?LightTexture.FULL_BRIGHT:light;
            for(var side:SIDES) {
                float nx=side.getStepX(),ny=side.getStepY(),nz=side.getStepZ();
                for(int i=0;i<4;i++) {
                    float u=i==0 || i==3 ? -1 : 1, v=i<2 ? -1 : 1;
                    float a=nx!=0 ? nx : nz!=0 ? nz*u : u;
                    float b=ny!=0 ? ny : v;
                    float c=nz!=0 ? nz : nx!=0 ? -nx*u : -ny*v;
                    out.addVertex(top.pose(),x+a*w/2,y+b*h/2,z+c*d/2).setColor(rgb)
                        .setUv(.5f,.5f).setOverlay(overlay).setLight(packed).setNormal(top,nx,ny,nz);
                }
            }
        }
        private static final Direction[] SIDES=Direction.values();
    }
}
