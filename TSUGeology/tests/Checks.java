package tsu.geology.sim;

import tsu.geology.Geology;
import tsu.geology.Geology.*;
import static tsu.geology.sim.Scene.*;
import java.util.*;
import java.awt.Container;
import java.awt.event.*;
import java.awt.image.BufferedImage;


import javax.swing.SwingUtilities;

public class Checks {
    static void check(boolean ok,String name){ if (!ok) throw new AssertionError(name); }
    static void verify(Scene scene) {
        Profile p=scene.profile;
        Geology geo=new Geology(p);
        byte[] replay=new byte[scene.blocks.length];
        var chunks=new ArrayList<Integer>();
        for(int i=0;i<144;i++) chunks.add(i);
        Collections.shuffle(chunks,new Random(125));
        for(int i:chunks) {
            int cx=i%12-6, cz=i/12-6;
            new Geology(p).generate(cx,cz,(x,z)->terrain(x,z,p.seed()),(x,y,z,ore)->{
                check((x>>4)==cx && (z>>4)==cz,"chunk boundary");
                int k=index(x,z)*HEIGHT+y-LOW;
                check(replay[k]==0,"duplicate");replay[k]=ore==Ore.IRON?FE:NI;
            });
        }
        int fe=0,ni=0,out=0,eligible=0;
        for(int x=-HALF;x<HALF;x++) for(int z=-HALF;z<HALF;z++) {
            Ground c=terrain(x,z,p.seed());
            Body body=geo.body(x,z,c);
            int count=0;
            for(int y=LOW;y<=HIGH;y++) {
                byte m=scene.at(x,y,z), original=c.material(y);
                Ore ore=geo.ore(x,y,z,c,body);
                check(m==switch(ore){case NONE->original;case IRON->FE;case NICKEL->NI;},"point query");
                check(replay[index(x,z)*HEIGHT+y-LOW]==(m>=FE?m:0),"order");
                if (body.contains(y) && original==ROCK) {
                    eligible++;
                    if(y==c.floor())check(m>=FE,"basal layer");
                } else check(m==original,"protected");
                if(m==FE)fe++; if(m==NI)ni++;
                if(m>=FE){count++;if(y==c.surface())out++;}
            }
            check(scene.reserves[index(x,z)]==count,"column");
        }
        check(scene.iron==fe && scene.nickel==ni && scene.exposed==out && scene.eligible==eligible,"stats");
        System.out.printf("seed %d: Fe %,d Ni %,d exposed %d hash %08x%n",p.seed(),fe,ni,out,Arrays.hashCode(scene.blocks));
    }
    static void layout(Container c) {
        c.doLayout();for(var child:c.getComponents()) if(child instanceof Container sub) layout(sub);
    }
    static void ui(Scene s) {
        Simulator sim=new Simulator(s.profile);sim.setSize(1380,780);layout(sim);sim.display(s);
        BufferedImage image=new BufferedImage(1380,780,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();sim.printAll(g);g.dispose();
        check(sim.atlas.side>0,"local render");
        sim.slider.setValue(-60);check(sim.atlas.y==-60 && sim.atlas.mode==1,"layer");
        for (int z=0;z<SIZE;z++) for (int x=0;x<SIZE;x++)
            check((sim.atlas.map.getRGB(x,z)&0xffffff)==Atlas.COLORS[s.at(x-HALF,-60,z-HALF)],"layer pixels");
        sim.mode.setSelectedIndex(2);check(sim.atlas.mode==2,"surface");
        Atlas a=sim.atlas;
        a.dispatchEvent(new MouseWheelEvent(a,MouseEvent.MOUSE_WHEEL,1,0,180,180,0,false,MouseWheelEvent.WHEEL_UNIT_SCROLL,1,-2));
        check(a.zoom>1,"zoom");
        a.dispatchEvent(new MouseEvent(a,MouseEvent.MOUSE_PRESSED,2,MouseEvent.BUTTON3_DOWN_MASK,100,100,1,false,3));
        a.dispatchEvent(new MouseEvent(a,MouseEvent.MOUSE_DRAGGED,3,MouseEvent.BUTTON3_DOWN_MASK,280,280,1,false,0));
        check(a.a.x!=a.b.x && a.a.y!=a.b.y && a.section.getWidth()>1,"diagonal");
    }
    public static void main(String[] args) throws Exception {
        Simulator.load(new String[0]); // embedded profile must be readable
        Scene s=new Scene(new Profile(42,88,68,0,154,12,24));verify(s);
        check(Arrays.hashCode(s.blocks)==0xd0face31,"v1 reference snapshot");
        Scene small=new Scene(new Profile(-1,20,20,0,180,100,0));verify(small);
        check(small.iron==small.eligible && small.nickel==0 && small.iron>0,"pure iron");
        for(int x:new int[]{-1,0})for(int z:new int[]{-1,0}) {
            Ground c=small.ground[index(x,z)];
            for(int y=LOW;y<=HIGH;y++) check(small.at(x,y,z)==(c.material(y)==ROCK?FE:c.material(y)),"four chunks");
        }
        Scene large=new Scene(new Profile(Long.MIN_VALUE,144,143,32,90,0,100));verify(large);
        check(large.exposed==0 && large.iron==0 && large.nickel>0,"hidden nickel");
        Ground flat=new Ground(80,-60,0,-1);
        Geology geo=new Geology(s.profile);
        check(geo.probability(80,flat)==.12 && geo.probability(10,flat)==.56 && geo.probability(-60,flat)==1,"gradient");
        SwingUtilities.invokeAndWait(()->ui(s));
        if (args.length>0 && args[0].equals("--window")) {
            Simulator.main(new String[]{"profiles/standard.properties"});
            try {
                for(int attempt=0;attempt<50;attempt++) {
                    Thread.sleep(100);
                    var ready=new java.util.concurrent.atomic.AtomicBoolean();
                    SwingUtilities.invokeAndWait(()->{
                        for (var window:java.awt.Window.getWindows())
                            if (window instanceof javax.swing.JFrame frame && frame.isShowing()
                                    && frame.getContentPane() instanceof Simulator sim && sim.atlas.scene!=null
                                    && sim.atlas.side>0 && sim.apply.isEnabled()) ready.set(true);
                    });
                    if (ready.get()) {System.out.println("Window ready");break;}
                    check(attempt<49,"visible frame");
                }
            } finally {
                SwingUtilities.invokeAndWait(()->{for (var w:java.awt.Window.getWindows()) w.dispose();});
            }
        }
        System.out.println("OK");
    }
}
