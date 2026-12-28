package tsu.geology.sim;

import tsu.geology.Region;
import tsu.geology.RegionConfig.Kind;
import java.util.*;
import java.awt.event.MouseEvent;
import javax.swing.SwingUtilities;
import static tsu.geology.sim.Supply.*;
import static tsu.geology.sim.Checks.check;

public class SupplyChecks {
    static double verify(Field f,long seed) {
        var scene=new Scene(f.p(),seed);
        Set<String> exposed=new HashSet<>();
        for(int x=-96;x<96;x++)for(int z=-96;z<96;z++) {
            int y=scene.ground[Scene.index(x,z)].surface();
            int block=scene.at(x,y,z);
            if(block>=Scene.FE)exposed.add(scene.label(block));
        }
        check(exposed.equals(f.exposed()),"actual surface");
        double exact=Arrays.stream(scene.counts).sum();
        double sum=Arrays.stream(scene.ores).mapToDouble(f::amount).sum();
        check(Math.abs(sum-f.total())<1e-6,"composition sum");
        return Math.abs(f.total()-exact)/Math.max(1,exact);
    }
    public static void main(String[] args) throws Exception {
        var config=Regional.load(null);var cfg=Settings.load(null);
        long seed=42;
        var raw=new Region(config,seed).query(-8000,-8000,8000,8000);
        List<Field> standard=fields(raw,seed,cfg.presets().getFirst());
        List<Field> rail=fields(raw,seed,cfg.presets().getLast());
        check(standard.stream().filter(f->f.p().family().kind()==Kind.surface).toList().equals(
                rail.stream().filter(f->f.p().family().kind()==Kind.surface).toList()),"unchanged starter fields");
        for(var fields:List.of(standard,rail)) {
            if(fields.isEmpty())continue;
            var sample=new ArrayList<>(fields);Collections.shuffle(sample,new Random(42));
            var errors=sample.stream().limit(30).mapToDouble(f->verify(f,seed)).summaryStatistics();
            System.out.printf("%d fields; %d complete scenes: mean abs relative error %.2f%%, max %.2f%%%n",
                    fields.size(),errors.getCount(),errors.getAverage()*100,errors.getMax()*100);
            var first=fields.getFirst();int x=first.p().x(),z=first.p().z();
            var selection=analyze(fields,null,x,z,1);
            check(Math.abs(selection.reserves().values().stream().mapToDouble(v->v).sum()-first.total())<1e-6,"radius");
            check(analyze(fields,"NOT-IN-PROFILE",x,z,2000).reserves().isEmpty(),"absent resource");
            double last=-1;
            for(var f:selection.industrial()) {
                check(f.distance(x,z)>=last && f.p().family().kind()!=Kind.surface,"industrial ordering");last=f.distance(x,z);
            }
        }
        var small=new Settings(cfg.presets(),cfg.starters(),cfg.walk(),cfg.radius(),3);
        check(Batch.run(config,small,seed,0,0,"Fe").equals(Batch.run(config,small,seed,0,0,"Fe")),"batch replay");
        var snap=Regional.Snapshot.create(config,seed);
        SwingUtilities.invokeAndWait(()->{
            var ui=new Regional(null);ui.showSnapshot(snap);ui.setSize(1190,810);Checks.layout(ui);
            var t=ui.transport;var chart=ui.chart;t.preset.setSelectedIndex(1);
            check(t.data.equals(rail),"switch preset");
            t.kind.setSelectedIndex(2);check(ui.visible.stream().allMatch(p->p.family().kind()==Kind.industrial),"class");
            var g=new java.awt.image.BufferedImage(1190,810,1).createGraphics();
            ui.printAll(g);g.dispose();
            chart.dispatchEvent(new MouseEvent(chart,MouseEvent.MOUSE_CLICKED,1,0,chart.left+10,chart.top+20,1,false,3));
            check(t.x<0 && t.z<0 && clipped(t.x,t.z,3000),"base click near edge");
        });
        System.out.println("Supply OK");
    }
}
