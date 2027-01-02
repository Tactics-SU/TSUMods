package tsu.geology.mod;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.*;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.*;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.extensions.common.*;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.client.gui.screens.Screen;

@EventBusSubscriber(modid="tsugeology",value=Dist.CLIENT)
public final class GpDisplay extends BlockEntityWithoutLevelRenderer {
    private static final ModelResourceLocation BODY=ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath("tsugeology","item/gp1_body"));
    private static final String[] METHODS={"MAG","EM","GR","ANY"};
    private static Signal last;
    private static int age,silence,trend;
    private static final int MINT=0xff77ffce, GOLD=0xffffbe49, ICE=0xff8dccff;
    private GpDisplay(Minecraft mc){super(mc.getBlockEntityRenderDispatcher(),mc.getEntityModels());}
    @SubscribeEvent static void model(ModelEvent.RegisterAdditional event){event.register(BODY);}
    @SubscribeEvent static void scroll(InputEvent.MouseScrollingEvent event){
        var mc=Minecraft.getInstance();double dy=event.getScrollDeltaY();
        if(dy==0||mc.screen!=null||mc.player==null||mc.player.isSpectator()||!Screen.hasShiftDown()||FieldSearch.held(mc.player).isEmpty())return;
        event.setCanceled(true);PacketDistributor.sendToServer(new Signal.Control(dy>0?0:3));
    }
    @SubscribeEvent static void setup(RegisterClientExtensionsEvent e){
        e.registerItem(new IClientItemExtensions(){
            private GpDisplay instance;
            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer(){
                if(instance==null)instance=new GpDisplay(Minecraft.getInstance());
                return instance;
            }
        },TSUGeology.gp.get());
    }
    @SubscribeEvent static void login(ClientPlayerNetworkEvent.LoggingIn e){
        last=null;silence=0;var connection=e.getConnection();
        GpItem.display=()->{
            var mc=Minecraft.getInstance();var stack=FieldSearch.held(mc.player);var legacy=new FieldScreen();
            int n=StationNet.tag(stack).getList(FieldStore.RUNS,10).size();
            mc.setScreen(n>0&&n<=Archive.LIMIT&&GpItem.charge(stack)>0?new GridView(legacy,n):legacy);
        };
        StationNet.gridReceiver=(s,c)->{if(c.connection()==connection)GridView.receive(s.data());};
        FieldPage.reset();
        StationNet.coreReceiver=(s,c)->{if(c.connection()==connection)CoreRecords.receive(s.sample());};
        StationNet.pageReceiver=(s,c)->{if(c.connection()==connection)FieldPage.receive(s);};
        StationNet.receiver=(v,c)->{if(c.connection()==connection)StationScreen.accept(v);};
        FieldSearch.receiver=(s,c)->{
            if(c.connection()!=connection)return;
            if(last==null||s.mode()!=last.mode())silence=0;
            trend=last==null||s.mode()!=last.mode()||s.method()!=last.method()||!s.complete()||!last.complete()?0:
                Integer.compare(Math.abs(s.value()),Math.abs(last.value()));
            last=s;age=0;
        };
    }
    @SubscribeEvent static void clone(ClientPlayerNetworkEvent.Clone e){last=null;silence=0;}
    @SubscribeEvent static void logout(ClientPlayerNetworkEvent.LoggingOut e){last=null;GpItem.display=()->{};FieldSearch.receiver=(s,c)->{};StationNet.receiver=(v,c)->{};StationNet.gridReceiver=(s,c)->{};StationNet.pageReceiver=(s,c)->{};StationNet.coreReceiver=(s,c)->{};FieldPage.reset();}
    @SubscribeEvent static void tick(ClientTickEvent.Post e){
        var mc=Minecraft.getInstance();var p=mc.player;
        var held=p==null?ItemStack.EMPTY:FieldSearch.active(p);
        if(!held.isEmpty()&&GpItem.target(held)>=0){last=null;return;}
        if(held.isEmpty()||p.isSpectator()||p.level().dimension()!=Level.OVERWORLD||++age>16||GpItem.charge(held)==0){last=null;return;}
        if(silence>0)silence--;
        if(last!=null&&last.complete()&&last.mode()==GpItem.mode(held)&&!GpItem.muted(held)&&!mc.isPaused()){
            int delay=last.soundDelay(GpItem.threshold(held));
            if(delay>0&&silence==0){
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_HAT.value(),1.6f,.28f));
                silence=delay;
            }
        }
    }
    private static void label(PoseStack pose,MultiBufferSource out,String str,int x,int y,float scale,int color){
        pose.pushPose();pose.translate(x,y,0);pose.scale(scale,scale,1);
        Minecraft.getInstance().font.drawInBatch(str,0,0,color,false,pose.last().pose(),out,Font.DisplayMode.NORMAL,0,LightTexture.FULL_BRIGHT);
        pose.popPose();
    }
    @Override public void renderByItem(ItemStack stack,ItemDisplayContext view,PoseStack pose,MultiBufferSource out,int light,int overlay){
        var mc=Minecraft.getInstance();
        mc.getItemRenderer().renderModelLists(mc.getModelManager().getModel(BODY),stack,light,overlay,pose,out.getBuffer(RenderType.cutout()));
        if(!view.firstPerson()||GpItem.charge(stack)==0||mc.player==null)return;
        var player=mc.player;
        boolean right=view==ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
        boolean main=right==(player.getMainArm()==net.minecraft.world.entity.HumanoidArm.RIGHT);
        if(!main&&player.getMainHandItem().getItem() instanceof GpItem)return;
        pose.pushPose();pose.translate(4.4/16,12.4/16,10.48/16);pose.scale(.00625f,-.00625f,.00625f);
        int mode=GpItem.mode(stack);
        String method=METHODS[mode];
        if(mode==Signal.ANY&&last!=null&&last.mode()==mode&&last.method()<3&&GpItem.target(stack)<0)method+=" "+METHODS[last.method()];
        label(pose,out,method,1,1,1,MINT);
        pose.pushPose();pose.translate(0,0,.8f);
        for(int m=0;m<3;m++)if(mode==Signal.ANY||mode==m)label(pose,out,"■",6+16*m,51,1.15f,0xff000000|Archive.COLORS[m]);
        pose.popPose();
        label(pose,out,(GpItem.muted(stack)?"!":"")+GpItem.charge(stack)*100/GpItem.MAX+"%",43,1,1,MINT);
        int target=GpItem.target(stack);
        if(target>=0){
            var t=StationNet.tag(stack);var pos=net.minecraft.core.BlockPos.of(t.getLong(t.contains("gpWaypoint2",4)?"gpWaypoint2":"gpBase"));
            double dx=pos.getX()+Detail.targetX(target)-player.getX(),dz=pos.getZ()+Detail.targetZ(target)-player.getZ();
            int sector=Math.floorMod(Math.round(Math.atan2(-dx,dz)*4/Math.PI),8);
            label(pose,out,Math.round(Math.hypot(dx,dz))+"m",2,15,1.4f,GOLD);
            label(pose,out,new Signal(mode,1,sector,true).direction(player.getYRot()),57,14,1.8f,MINT);
            label(pose,out,"ARCHIVE",2,33,1,ICE);
        }else if(last==null||last.mode()!=mode||!last.complete())label(pose,out,last==null||last.mode()!=mode?"...":"--- ?",8,16,2,ICE);
        else {
            int v=last.value(),color=v<0?ICE:GOLD;
            label(pose,out,(v>0?"+":"")+v,1,14,1.8f,color);
            String dir=last.direction(player.getYRot());
            label(pose,out,dir,52,14,1.8f,MINT);
            label(pose,out,trend>0?"+":trend<0?"-":"=",44,17,1,MINT);
            int bars=(Math.abs(v)*8+50)/100;
            label(pose,out,"|",35,33,1,0xffffffff);
            for(int i=1;i<=8;i++)for(int sign=-1;sign<=1;sign+=2)
                label(pose,out,"|",35+4*i*sign,33,1,i<=bars&&sign*v>0?color:0xff34665f);
        }
        pose.popPose();
    }
}
