package tsu.geology.sim;

import java.util.*;
import static tsu.geology.sim.Drilling.*;
import static tsu.geology.sim.Shapes.check;

/** Field choices and drilling finish before retrospective grading. */
public class DrillTrials {
    record Run(String method,int depth,List<Core> cores,long cost,long ticks){}
    static void attempt(Ground ground,List<Run> results,String method,List<Site> points,int depth,boolean stopOnOre){
        var r=new Drilling(ground);
        for(var p:points){
            r.install(p);r.power=40000;r.start(depth);r.advance(5000);
            var c=r.history.getLast();check(c.state()==State.LIMIT||c.state()==State.BOTTOM);
            if(stopOnOre&&c.positive())break;
        }
        results.add(new Run(method,depth,List.copyOf(r.history),r.spent,r.ticks));
    }
    static List<Run> field(Sounding s,Sounding.Cell c,int m){
        var runs=new ArrayList<Run>();var ground=scene(s.world);var grid=new ArrayList<Site>();
        for(int dx=-40;dx<=40;dx+=40)for(int dz=-40;dz<=40;dz+=40)grid.add(new Site(c.x()+dx,c.z()+dz));
        int channel=m>=3?Sounding.best(c.values()):m;
        var coarse=Traverse.rank(s.sheet,c,channel,false);var fine=Traverse.rank(Traverse.survey(s,c),c,channel,true);
        for(int depth:new int[]{80,160}){
            attempt(ground,runs,"centre",List.of(grid.get(4)),depth,false);
            for(int n=1;n<=3;n++){
                attempt(ground,runs,"sheet"+n,coarse.subList(0,n),depth,false);
                attempt(ground,runs,"fine"+n,fine.subList(0,n),depth,false);
            }
            attempt(ground,runs,"fineStop3",fine,depth,true);
            attempt(ground,runs,"grid9",grid,depth,false);
        }
        return runs;
    }
    static class Score {
        int trials,hits,other,metres,blank,moves,dry,firstMax;long fe,ticks,extra;
        void add(Run r,int first,boolean ore){
            trials++;if(first!=Integer.MAX_VALUE){hits++;firstMax=Math.max(firstMax,first);}else if(ore)other++;
            moves+=r.cores.size()-1;fe+=r.cost;ticks+=r.ticks;
            extra+=30L*(r.cores.size()-1)+(r.method.startsWith("fine")?60:0);
            for(var c:r.cores){metres+=c.metres();if(!c.positive())dry++;
                for(var i:c.intervals())if(i.block().type()!=Material.ORE)blank+=i.to()-i.from()+1;
            }
        }
        void report(String key){
            System.out.printf(Locale.ROOT,"%s n=%d hit=%d otherOnly=%d dryHoles=%d moves=%d metres=%d nonOre=%d FE=%d drillSec=%.1f extraSec=%d m/hit=%.1f sec/hit=%.1f maxFirst=%d%n",key,trials,hits,other,dry,moves,metres,blank,fe,ticks/10.,extra,metres/(double)hits,(ticks/10.+extra)/hits,firstMax);
        }
    }
    public static void main(String[] args)throws Exception{
        var totals=new TreeMap<String,Score>();int absent=0;
        for(var preset:Control.MODES)for(int seed=42;seed<82;seed++){
            var w=new Industrial(seed,preset,Industrial.Mode.DEEP,0,0);var s=new Sounding(w);
            for(int m=0;m<5;m++){
                var t=Blind.walk(s,m);if(t.goal()==null){absent++;continue;}
                var runs=field(s,t.goal(),m);
                var owner=Blind.target(s,t.goal(),m);
                String group=t.depth()>=0&&Blind.owns(w,owner,t)?"confirmed":Blind.reachable(w,owner)?"miss":"deep";
                for(var r:runs){
                    int first=Integer.MAX_VALUE;boolean ore=false;
                    for(var core:r.cores){
                        int d=Blind.line(w,owner,core.site().x(),core.site().z());
                        if(d<core.metres()){check(core.positive());first=Math.min(first,d);}ore|=core.positive();
                    }
                    if(group.equals("deep")&&r.depth==160&&r.method.equals("fine1")&&first>80&&first<Integer.MAX_VALUE)
                        System.out.printf("extend %s seed=%d m=%d goal=%d/%d site=%s depth=%d%n",preset,seed,m,t.goal().x(),t.goal().z(),r.cores.getFirst().site(),first);
                    for(var subset:List.of("all",group,preset))totals.computeIfAbsent(subset+"/"+r.depth+"/"+r.method,k->new Score()).add(r,first,ore);
                }
            }
        }
        check(absent==25&&totals.get("all/160/centre").trials==375&&totals.get("miss/160/centre").trials==78);
        check(totals.get("deep/160/centre").hits==11&&totals.get("deep/160/grid9").hits==22&&totals.get("deep/160/grid9").firstMax==115);
        System.out.println("400 attempts; absent="+absent+"; extraSec: 60 per fine survey, 30 per move (assumptions)");totals.forEach((key,v)->v.report(key));
    }
}
