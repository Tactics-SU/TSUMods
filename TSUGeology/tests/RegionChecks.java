package tsu.geology.sim;

import tsu.geology.*;
import tsu.geology.Region.*;
import java.io.*;
import java.util.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import javax.swing.*;
import static tsu.geology.sim.Checks.*;
import static tsu.geology.sim.Scene.*;

public class RegionChecks {
    static void config() throws IOException {
        String text="""
            version=2
            seed=99
            provinceStep=3000
            districtStep=1000
            province.new=Север;010203;1;my:1
            district.my=Район;100;300;1;new:1
            family.new=Тест;ffffff;surface;24;24;0;20;100;Ti:1
            """;
        var c=RegionConfig.load(new StringReader(text));
        var p=new Region(c,99).query(-1000,-1000,1000,1000).getFirst();
        Scene scene=new Scene(p,99);
        check(scene.ores[0].equals("Ti") && scene.counts[0]==scene.eligible && scene.exposed>0,"external family");
        for(String bad:List.of(text.replace("my:1","other:1"),text.replace("Ti:1","Ti:0"),text+"seed=7\n")) {
            try {RegionConfig.load(new StringReader(bad));throw new AssertionError("bad config");}
            catch(IllegalArgumentException expected) { }
        }
    }
    static void verifyLocal(Deposit p,long seed) {
        var s=new Scene(p,seed);
        var geo=new Geology(p.family().profile(p.seed()));
        for(int z=-HALF;z<HALF;z++)for(int x=-HALF;x<HALF;x++) {
            Ground col=terrain(x+p.x(),z+p.z(),seed);
            var body=geo.body(x,z,col);
            for(int y=LOW;y<=HIGH;y++) {
                double f=geo.mineral(x,y,z,col,body);
                int expected=f<0?col.material(y):FE+p.family().ores().index(f);
                check(s.at(x,y,z)==expected,"local composition and seams");
            }
        }
        check(Arrays.stream(s.counts).sum()>0,"empty deposit");
    }
    static void preview(JPanel panel,String name) {
        panel.setSize(1190,810);layout(panel);
        var image=new BufferedImage(1190,810,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();panel.printAll(g);g.dispose();
        try {ImageIO.write(image,"png",new File("build/"+name+".png"));}
        catch(IOException e){throw new AssertionError(e);}
    }
    public static void main(String[] args) throws Exception {
        config();
        var c=Regional.load(null);
        var snap=Regional.Snapshot.create(c,c.seed());
        var fields=snap.fields();
        var parts=new HashSet<Deposit>();
        int[] edges={-8000,-3201,0,1317,8000};
        for(int i=3;i>=0;i--)for(int j=3;j>=0;j--)
            parts.addAll(new Region(c,c.seed()).query(edges[i],edges[j],edges[i+1],edges[j+1]));
        check(parts.size()==fields.size() && parts.containsAll(fields),"viewport independence");
        var examples=new TreeMap<String,Deposit>();
        for(Deposit p:fields) {
            check(snap.region().province(p.x(),p.z()).equals(p.area().site()),"province");
            check(fields.stream().noneMatch(q->p!=q && Math.abs(p.x()-q.x())<192 && Math.abs(p.z()-q.z())<192),"spacing");
            examples.putIfAbsent(p.family().name(),p);
        }
        for(var p:examples.values())verifyLocal(p,c.seed());
        System.out.printf("%d fields / %d districts / %d families%n",fields.size(),fields.stream().map(Deposit::area).distinct().count(),examples.size());
        if(fields.isEmpty())return;
        SwingUtilities.invokeAndWait(()->{
            var ui=new Regional(null);ui.showSnapshot(snap);preview(ui,"transport");
            ui.resource.setSelectedIndex(1);String ore=(String)ui.resource.getSelectedItem();
            check(ui.visible.stream().allMatch(p->p.family().ores().ids().contains(ore)),"filter");
            preview(Regional.local(fields.getFirst(),c.seed()),"detail");
        });
        if(args.length>0) {
            Regional.main(new String[]{"profiles/region.properties"});
            try {
                for(int i=0;i<60;i++) {
                    Thread.sleep(100);var ok=new java.util.concurrent.atomic.AtomicBoolean();
                    SwingUtilities.invokeAndWait(()->{
                        for(var f:java.awt.Frame.getFrames()) if(f instanceof JFrame w && w.isShowing()
                            && w.getContentPane() instanceof Regional ui && ui.snapshot!=null && ui.chart.side>0){
                            var p=ui.visible.getFirst();var chart=ui.chart;
                            chart.dispatchEvent(new java.awt.event.MouseEvent(chart,java.awt.event.MouseEvent.MOUSE_CLICKED,1,0,
                                chart.left+chart.pixel(p.x()),chart.top+chart.pixel(p.z()),1,false));
                            check(Arrays.stream(java.awt.Frame.getFrames()).anyMatch(v->v!=w && v.isShowing()),"detail window");
                            ok.set(true);
                        }
                    });
                    if(ok.get()){System.out.println("Region and detail windows OK");break;}
                    check(i<59,"region window timeout");
                }
            } finally {SwingUtilities.invokeAndWait(()->{for(var w:java.awt.Window.getWindows())w.dispose();});}
        }
    }
}
