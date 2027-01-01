package su.tactics.multiblocks.api;

import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import su.tactics.multiblocks.api.Blueprint.*;
import su.tactics.multiblocks.api.Inspection.*;

/** Preview only: never override a correct replacement. Reserve constrained roles before fill. */
public final class Suggestions {
    private Suggestions() {}
    public static Map<BlockPos,Option> choose(Blueprint plan, Result report, Predicate<Detail> free,
                                                Predicate<Option> held) {
        var result=new LinkedHashMap<BlockPos,Option>();
        var candidates=report.details().stream()
            .filter(d->d.cell().kind()==Kind.PART && d.cell().airOption()==null && d.match()==null && free.test(d)).toList();
        var limited=new HashSet<String>();
        for(var limit:plan.limits()){
            var role=limit.role();
            limited.add(role);
            int have=report.positions(role).size();
            int need=Math.max(0,limit.min()-have);
            // Prefer the example positions. Only relocate the minimum, not optional extras.
            for(boolean preset:new boolean[]{true,false}){
                for(var d:candidates){
                    if(!preset && need<=0) break;
                    if(preset && have>0 && need<=0) break;
                    var opt=d.cell().option(role);
                    if(opt==null || result.containsKey(d.pos()) || (opt==d.cell().choices().getFirst())!=preset) continue;
                    result.put(d.pos(),opt);
                    need--;
                }
            }
        }
        for(var d:candidates){
            if(result.containsKey(d.pos())) continue;
            Option selected=null;
            for(var opt:d.cell().choices()){
                if(limited.contains(opt.role())) continue;
                if(selected==null) selected=opt;
                if(held.test(opt)){selected=opt;break;}
            }
            if(selected!=null) result.put(d.pos(),selected);
        }
        if(!Features.of(plan).rules().isEmpty()){
            var fixed=new HashMap<String,String>();
            var preferred=new HashMap<String,String>();
            for(var d:report.details()){
                // Optional positions have no single replacement target. Their hints are computed as a group.
                if(d.cell().airOption()!=null){
                    fixed.put(d.cell().key(),d.cell().choices().getFirst().role());
                    continue;
                }
                if(d.match()!=null) fixed.put(d.cell().key(),d.match().role());
                var o=result.get(d.pos());
                if(o!=null) preferred.put(d.cell().key(),o.role());
            }
            var completed=Features.complete(plan,fixed,preferred);
            if(completed.isEmpty()) return Map.of();
            for(var d:candidates) result.put(d.pos(),d.cell().option(completed.get().get(d.cell().key())));
        }
        return Collections.unmodifiableMap(result);
    }
}
