package su.tactics.multiblocks.client;

public final class CameraChecks {
    public static void checkSwap(su.tactics.multiblocks.api.Inspection.Result report){
        var swap=Materials.replacements(report,java.util.Map.of(),java.util.Map.of("P",1));
        assert swap.size()==1 && swap.values().iterator().next().role().equals("P");
        assert report.positions("P").isEmpty();
    }
    public static void run(){
        var c=new PreviewCamera();
        assert c.zoom==1;
        c.rotate(0,-8);
        assert c.yaw==35 && c.pitch==16;
        c.rotate(0,8);
        assert c.yaw==35 && c.pitch==24;
        c.rotate(5,0);
        assert c.yaw==40 && c.pitch==24;
        c.reset();
        assert !c.scroll(-0.1,42,1) && !c.scroll(62,-0.1,1);
        assert !c.scroll(124,0,1) && !c.scroll(0,84,1);
        assert !c.scroll(130,20,1) && !c.scroll(62,90,1) && !c.scroll(62,110,1);
        assert !c.scroll(62,42,0) && c.zoom==1;
        c.yaw=90; c.pitch=-12;
        assert c.scroll(0,0,0.5) && c.zoom>1 && c.zoom<1.2;
        assert c.scroll(123.99,83.99,-0.5) && Math.abs(c.zoom-1)<1e-10;
        assert c.scroll(62,42,100) && c.zoom==4 && c.scroll(62,42,1) && c.zoom==4;
        assert c.scroll(62,42,-100) && c.zoom==0.5 && c.scroll(62,42,-1) && c.zoom==0.5;
        assert c.yaw==90 && c.pitch==-12;
        assert new PreviewCamera().zoom==1;
        c.panX=29;c.panY=-15;
        c.reset();
        assert c.panX==0 && c.panY==0;
        var rows=new java.util.LinkedHashMap<String,Materials.Row>();
        for(int i=0;i<36;i++) Materials.add(rows,"case",i<20);
        Materials.add(rows,"glass",true);
        assert rows.get("case").shortage(12)==4 && rows.get("case").shortage(30)==0;
        assert rows.get("glass").shortage(0)==0;
        assert c.zoom==1 && c.yaw==35 && c.pitch==24;
        var origin=net.minecraft.world.phys.Vec3.ZERO;
        c.preset(0);
        c.panX=12;c.panY=3;
        assert c.ray(84,35,30,10,origin).distanceTo(new net.minecraft.world.phys.Vec3(1,1,-3))<1e-5;
        c.preset(1);
        assert c.ray(62,42,30,10,origin).distanceTo(new net.minecraft.world.phys.Vec3(-3,0,0))<1e-5;
        c.preset(2);
        assert c.ray(62,42,30,10,origin).distanceTo(new net.minecraft.world.phys.Vec3(0,3,0))<1e-5;
        System.out.println("PASS: viewport, wheel limits, reset, isolation, camera rays, pan, material counts");
    }
}
