package tsu.geology.sim;
import tsu.geology.*;
import java.util.*;
import static tsu.geology.sim.Checks.check;

public class WorldChecks {
    public static void main(String[] args)throws Exception {
        var cfg=Regional.load("@playable");var settings=Supply.Settings.load("@playable");
        for(var preset:settings.presets()) {
            var rules=preset.rules();
            check(rules.multiplier(100)==1 && rules.multiplier(4768)==2 && rules.multiplier(32000)==8,"distance curve");
            for(int seed=42;seed<142;seed++) {
                var plan=new WorldPlan(cfg,seed,preset,-473,912,(x,z)->true);
                var start=plan.query(-1241,144,296,1681);
                check(plan.starters.size()==6 && start.containsAll(plan.starters),"starter set");
                var q=plan.starters.getFirst();double dist=Math.hypot(q.x()+473,q.z()-912);
                check(Starter.quarry(q)&&dist>=20&&dist<=40,"near cut");
                check(q.family().ores().ids().equals(List.of("Fe","Cu","Coal")),"basic resources");
                for(int u=1;u<=11;u++)check(Math.abs(Starter.cut(u,0,q.seed())-Starter.cut(u-1,0,q.seed()))<=1,"walkable ramp");
                for(var p:plan.starters) {
                    var mix=p.family().ores();
                    check(mix.ids().size()==3&&mix.ids().containsAll(rules.ores())&&mix.values().equals(List.of(60,20,20)),"full starter mixture");
                    var sample=Supply.survey(p,seed);
                    check(!sample.exposed().isEmpty(),"dry starter surface");
                }
                for(var p:start)if(!Starter.is(p))check(Math.hypot(p.x()+473,p.z()-912)>768,"exclusive region");
            }
            var custom=new Properties();custom.setProperty("starter.primaryWeight","4");custom.setProperty("starter.secondaryWeight","1");
            for(var d:Starter.read(custom).at(42,List.of("Cu","Fe","Coal","Sn"),0,0,(x,z)->true)) {
                var mix=d.family().ores();
                check(mix.ids().containsAll(List.of("Fe","Cu","Coal","Sn"))&&mix.total()==7&&mix.values().equals(List.of(4,1,1,1)),"custom mix");
            }
            var plan=new WorldPlan(cfg,42,preset,0,0,(x,z)->true);
            var remote=plan.query(30000,-4000,38000,4000).stream().max(Comparator.comparingInt(p->p.family().width())).orElseThrow();
            var other=plan.query(-8000,-8000,8000,8000).stream().filter(Starter::quarry).filter(d->!plan.starters.contains(d)).findFirst().orElseThrow();
            check(other.family().width()==28&&plan.query(other.x(),other.z(),other.x()+1,other.z()+1).contains(other),"stable extra quarry");
            new Scene(remote,42);
            System.out.printf("%s: 100 starts OK, far %dx%d%n",preset.name(),remote.family().width(),remote.family().length());
        }
    }
}
