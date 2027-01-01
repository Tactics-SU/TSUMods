package tsu.geology.sim;

import tsu.geology.Starter;
import java.io.*;
import java.util.*;
import java.awt.event.*;
import javax.swing.*;
import static java.lang.Math.*;

public class ExplorationChecks {
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);}
    static void station()throws Exception{
        var s=new Station(new Prospecting(-77,null));
        var quarry=s.world.quarries.getFirst();var cut=new Scene(s.world,quarry);
        int h=Scene.terrain(quarry.x(),quarry.z(),s.world.seed).surface();
        check(cut.at(0,h,0)==Scene.AIR&&cut.ground[Scene.index(0,0)].surface()==h-6,"quarry section");
        for(int i=0;i<cut.ores.length;i++){
            int count=0;
            for(int x=-8;x<=8;x++)for(int z=-8;z<=8;z++)for(int y=h-14;y<=h+2;y++)if(cut.at(x,y,z)==Scene.FE+i)count++;
            check(count==s.world.hammer(quarry.x(),h-6,quarry.z()).getOrDefault(cut.ores[i],0),"section vs probe");
        }
        s.select(0,2,4);s.start();int n=s.total;
        s.power=false;s.tick(1);check(s.queue.size()==n,"power");
        s.power=true;s.energy=60;s.radio=false;s.tick(2);
        check(s.queue.size()==n-2&&s.energy==0,"cost");
        var out=new ByteArrayOutputStream();s.save(out);
        var t=Station.load(new ByteArrayInputStream(out.toByteArray()),null);
        var a=t.sheet();check(Arrays.equals(a.data,s.sheet().data)&&!t.radio&&t.world.seed==-77,"load");
        for(var v:a.received)check(Float.isNaN(v),"offline leak");
        t.radio=true;t.sync();check(Arrays.equals(a.data,a.received),"sync");
        t.start();check(t.queue.size()==n-2,"resume");t.energy=100000;t.tick(120);
        for(int i=0;i<a.data.length;i++)check(!Float.isNaN(a.data[i])==(a.quadrant(i)==4&&a.distance(i)<=2048),"sector");
        t.select(2,1,0);check(t.sheet().cell==32&&t.sheet().radius==8192,"III");
        long start=System.nanoTime();t.start();t.speedup=60;t.energy=1e7;
        while(t.scanning)t.tick(.1);
        System.out.printf("Level III: %d cells in %.3f s (unpaced)%n",t.total,(System.nanoTime()-start)/1e9);
    }
    static void field()throws Exception{
        int leads=0,hits=0,probes=0;long start=System.nanoTime();
        for(long seed:new long[]{42,-1,0,43,99,124,Long.MIN_VALUE,17}){
            var w=new Prospecting(seed,null);var s=new Station(w);var a=s.sheet();
            s.start();s.speedup=60;while(s.scanning)s.tick(1);
            int best=-1;
            for(int i=0;i<a.data.length;i++)if(a.distance(i)>768&&a.received[i]>.15&&(best<0||a.received[i]>a.received[best]))best=i;
            if(best>=0){
                leads++;int x=a.x(best),z=a.z(best);double peak=0;
                for(int u=x-64;u<=x+64;u+=16)for(int v=z-64;v<=z+64;v+=16)peak=max(peak,abs(w.measure(0,u,w.surface(u,v),v,32).strength()));
                var initial=w.measure(0,x,w.surface(x,z),z,32);
                if(peak>.01)hits++;System.out.printf("seed %d: forecast %.3f, arrival %.3f, peak %.3f%n",seed,a.received[best],initial.strength(),peak);
            }else System.out.println("seed "+seed+": no strong remote lead");
            var d=w.sources.stream().map(Prospecting.Source::body).filter(p->!Starter.is(p)&&p.family().ores().ids().contains("Fe")&&abs(p.x())<7000&&abs(p.z())<7000).findFirst().orElseThrow();
            var scene=new Scene(d,seed);int y=w.surface(d.x(),d.z())-12,count=0;
            for(int x=-8;x<=8;x++)for(int z=-8;z<=8;z++)for(int h=y-8;h<=y+8;h++)if(scene.at(x,h,z)==Scene.FE)count++;
            check(count>0&&w.hammer(d.x(),y,d.z()).getOrDefault("Fe",0)==count,"Scene comparison "+seed);probes++;
            check(w.measure(0,d.x(),y,d.z(),32).strength()>.01,"magnetic response");
        }
        check(leads>0&&leads==hits,"field leads");
        System.out.printf("%d/%d strong leads confirmed; %d probes vs Scene; %.3f s%n",hits,leads,probes,(System.nanoTime()-start)/1e9);
    }
    static JToggleButton portable(java.awt.Container parent){
        for(var c:parent.getComponents()){
            if(c instanceof JToggleButton b&&"portable".equals(b.getName()))return b;
            if(c instanceof java.awt.Container p){var b=portable(p);if(b!=null)return b;}
        }
        return null;
    }
    static void gui(boolean show)throws Exception{
        var s=new Station(new Prospecting(Exploration.DEFAULT_SEED,null));
        SwingUtilities.invokeAndWait(()->{
            var ui=new Exploration(s);var map=ui.map;JFrame window=null;
            try{
                if(show){window=Regional.window("Exploration smoke",ui);check(ui.isShowing(),"window");}
                ui.scan.doClick(0);map.tick(2.5);check(s.queue.size()==s.total-6,"gradual");
                map.engineering=true;ui.updatePanel();check(map.pulses.size()==2,"wave display");
                RegionChecks.preview(ui,"pulses");map.engineering=false;
                s.speedup=60;while(s.scanning)map.tick(1);ui.updatePanel();
                RegionChecks.preview(ui,"exploration");
                map.dispatchEvent(new MouseEvent(map,MouseEvent.MOUSE_CLICKED,1,0,map.getWidth()/2+60,map.getHeight()/2,1,false,MouseEvent.BUTTON3));
                map.tick(.1);check(map.x>0,"walk");map.keys.add(KeyEvent.VK_W);map.tick(.1);check(map.z<0&&!map.walking,"WASD");map.keys.clear();
                map.keys.clear();map.overview();
                // The walk uses only the receiver, not the catalogue of deposits.
                var sheet=s.sheet();int best=-1;
                for(int i=0;i<sheet.received.length;i++)if(sheet.distance(i)>768&&sheet.received[i]>.15&&(best<0||sheet.received[i]>sheet.received[best]))best=i;
                check(best>=0,"first launch");
                map.dispatchEvent(new MouseEvent(map,MouseEvent.MOUSE_CLICKED,2,0,map.u(sheet.x(best)),map.v(sheet.z(best)),1,false,MouseEvent.BUTTON1));
                s.radio=false;map.walking=true;
                for(int i=0;i<200&&map.walking;i++)map.tick(.25);
                check(map.target.distance(map.x,map.z)<.001,"arrival");
                portable(ui.side).doClick(0);map.tick(.25);
                check(map.speed==5&&map.strength()>.01&&s.battery<100,"autonomous receiver");
                ui.updatePanel();RegionChecks.preview(ui,"local");
                for(int i=0;i<12;i++){
                    double heading=atan2(map.reading.south(),map.reading.east());
                    map.x+=cos(heading);map.z+=sin(heading);map.tick(.25);
                }
                map.hammer();System.out.println("Blind probe: "+map.sample);
                if(map.sample.contains("нет признаков")){map.depth=10;map.hammer();}
                check(!map.sample.contains("нет признаков"),"blind field probe");
                map.engineering=true;ui.updatePanel();RegionChecks.preview(ui,"engineering");
                if(show){var d=s.world.sources.getFirst().body();map.section(d.x(),d.z());check(Arrays.stream(java.awt.Window.getWindows()).filter(java.awt.Window::isShowing).count()>=2,"sections");}
            }finally{if(show)for(var w:java.awt.Window.getWindows())w.dispose();}
        });
    }
    public static void main(String[] args)throws Exception{
        if(args.length==0){station();field();}gui(args.length!=0);System.out.println("Exploration PASS, GUI="+(args.length!=0));
    }
}
