package su.tactics.multiblocks.api;

import java.util.*;
import java.util.function.Predicate;
import su.tactics.multiblocks.api.Blueprint.*;
import su.tactics.multiblocks.api.Inspection.*;

/** Interchangeable slots. A count rule supplies the domain, not a preferred position. */
public final class OptionalParts {
    private OptionalParts(){}
    public record Group(List<Cell> cells,List<String> roles,int min,int max,String message) {
        public Group { cells=List.copyOf(cells);roles=List.copyOf(roles); }
        public Hint hint(Map<String,Detail> details,Predicate<Option> held){
            var free=new ArrayList<Detail>();
            var installed=new LinkedHashSet<String>();
            int n=0;
            for(var c:cells){
                var d=details.get(c.key());
                if(d==null||d.match()==null) continue; // obstacle, never a build target
                if(d.match().isAir()) free.add(d);
                else { installed.add(d.match().role());n++; }
            }
            int need=Math.max(0,min-n);
            if(need==0 || installed.size()>1) return new Hint(need,null,List.of());
            var sample=cells.getFirst();
            String role=installed.isEmpty()?roles.stream().filter(r->held.test(sample.option(r))).findFirst()
                .orElse(roles.getFirst()):installed.iterator().next();
            return new Hint(need,role,List.copyOf(free));
        }
    }
    public record Hint(int need,String role,List<Detail> candidates) {}
    public static boolean scoped(Features.Rule rule,List<Group> groups){
        if(!(rule.accepts() instanceof Features.Rule.Count || rule.accepts() instanceof Features.Rule.Exclusive)) return false;
        return groups.stream().anyMatch(g->rule.cells().size()==g.cells.size() &&
            g.cells.stream().allMatch(c->rule.cells().contains(c.key())));
    }
    // Only cache registered templates, never generated shapes beyond Cuboids' own cache.
    private static final Map<Blueprint,List<Group>> registered=new IdentityHashMap<>();
    static void remember(Blueprint b,List<Group> groups){registered.put(b,groups);}
    public static List<Group> groups(Blueprint b){
        var known=registered.get(b);
        return known!=null?known:groups(b,Features.of(b));
    }
    static List<Group> groups(Blueprint b,Features.Profile profile){
        if(b.cells().stream().noneMatch(c->c.airOption()!=null)) return List.of();
        var result=new ArrayList<Group>();
        var used=new HashSet<String>();
        for(var c:b.cells()) if(c.airOption()!=null) for(var o:c.choices()){
            if(profile.port(o.role())!=null || b.limits().stream().anyMatch(l->l.role().equals(o.role())))
                throw new IllegalArgumentException("Optional slots use group rules, not ports or limits: "+o.role());
        }
        for(var rule:profile.rules()){
            if(!(rule.accepts() instanceof Features.Rule.Count count)||rule.cells().isEmpty()) continue;
            var cells=new ArrayList<>(b.cells().stream().filter(c->rule.cells().contains(c.key())).toList());
            if(cells.stream().noneMatch(c->c.airOption()!=null)) continue;
            // Stable example order: occupied preset positions first, then blueprint order.
            cells.sort(Comparator.comparing(c->c.choices().getFirst().isAir()));
            for(var c:cells){
                var roles=new HashSet<String>();
                for(var o:c.choices()) if(!o.isAir()) roles.add(o.role());
                if(c.airOption()==null || !used.add(c.key()) || !roles.equals(count.roles()) || count.max()>cells.size())
                    throw new IllegalArgumentException("Invalid optional group: "+rule.translationKey());
            }
            var types=cells.getFirst().choices().stream().filter(o->!o.isAir()).map(Option::role).toList();
            result.add(new Group(cells,types,count.min(),count.max(),rule.translationKey()));
        }
        for(var c:b.cells()) if(c.airOption()!=null && !used.contains(c.key()))
            throw new IllegalArgumentException("Missing count rule for "+c.key());
        return List.copyOf(result);
    }
}
