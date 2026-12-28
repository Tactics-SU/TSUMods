package tsu.geology.sim;

import tsu.geology.*;
import java.util.*;

/** Run against each version's original simulator jar, with that jar first on the classpath. */
public class DepthChecks {
    public static void main(String[] args)throws Exception {
        var cfg=Regional.load("@playable");var preset=Supply.Settings.load("@playable").presets().getFirst();
        long total=0,central=0,extra=0;int deepest=100,shallowest=-64,maxGap=0;
        var counts=new TreeMap<String,Integer>();
        boolean solid=Arrays.asList(args).contains("--solid");
        for(int seed=42;seed<142;seed++) {
            var plan=new WorldPlan(cfg,seed,preset,0,0,(x,z)->true);
            extra+=plan.query(-8000,-8000,8000,8000).stream().filter(Starter::quarry).count()-1;
            for(var d:plan.starters) {
                int base=Scene.terrain(d.x(),d.z(),seed).surface();
                int[] layers=new int[160];int world=seed;
                for(int cx=(d.x()-16)>>4;cx<=(d.x()+16)>>4;cx++)for(int cz=(d.z()-16)>>4;cz<=(d.z()+16)>>4;cz++)
                    d.generate(cx,cz,(x,z)->{
                        var c=Scene.terrain(x,z,world);
                        return solid?new Scene.Ground(c.surface(),c.floor(),0,-1):c;
                    },(x,y,z,i)->{
                        int cut=Starter.quarry(d)?Starter.cut(x-d.x(),z-d.z(),d.seed()):0;
                        if(cut>0 && y>base-cut && Scene.terrain(x,z,world).surface()<=base+12)return;
                        layers[y+64]++;counts.merge(d.family().ores().ids().get(i),1,Integer::sum);
                    });
                int n=Arrays.stream(layers).sum();total+=n;if(Starter.quarry(d))central+=n;
                int bottom=0;while(layers[bottom]==0)bottom++;
                shallowest=Math.max(shallowest,bottom-64);deepest=Math.min(deepest,bottom-64);
                int gap=0;for(int i=bottom;i<base+64-7;i++) {
                    gap=layers[i]==0?gap+1:0;maxGap=Math.max(maxGap,gap);
                }
            }
        }
        System.out.printf("100 districts: total %d central %d bottom %d..%d max gap %d additional %d %s%n",total,central,deepest,shallowest,maxGap,extra,counts);
    }
}
