package su.tactics.multiblocks.api;

import java.util.*;
import java.util.function.*;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import net.minecraft.network.chat.Component;
import su.tactics.multiblocks.api.Blueprint.*;
import su.tactics.multiblocks.api.Multiblocks.Entry;

/** Optional metadata per blueprint. Register on both sides during common setup. */
public final class Features {
    private Features(){}
    public record Rule(String translationKey,Set<String> cells,Predicate<Map<String,String>> accepts){
        public Rule {
            cells=Set.copyOf(cells);
            Objects.requireNonNull(accepts);
            if(translationKey.isBlank()) throw new IllegalArgumentException("Empty rule key");
        }
        public static Rule same(String message,Set<String> keys){
            var group=Set.copyOf(keys);
            return new Rule(message,group,m->group.stream().map(m::get).distinct().count()<=1);
        }
        record Count(Set<String> keys, Set<String> roles,int min,int max) implements Predicate<Map<String,String>> {
            public boolean test(Map<String,String> m){
                long n=m.entrySet().stream().filter(e->(keys.isEmpty()||keys.contains(e.getKey()))&&roles.contains(e.getValue())).count();
                return n>=min&&n<=max;
            }
        }
        public static Rule count(String message,Set<String> keys,Set<String> roles,int min,int max){
            var group=Set.copyOf(keys);var options=Set.copyOf(roles);
            if(min<0||max<min) throw new IllegalArgumentException(message);
            return new Rule(message,group,new Count(group,options,min,max));
        }
        public static Rule exclusive(String message,Set<String> keys,Set<String> roles){
            var group=Set.copyOf(keys);var options=Set.copyOf(roles);
            if(group.isEmpty()) throw new IllegalArgumentException("Missing exclusive group");
            return new Rule(message,group,new Exclusive(group,options));
        }
        record Exclusive(Set<String> keys,Set<String> roles) implements Predicate<Map<String,String>> {
            public boolean test(Map<String,String> m){
                return keys.stream().map(m::get).filter(Objects::nonNull)
                    .filter(roles::contains).distinct().limit(2).count()<=1;
            }
        }
        public static Rule exclusive(String message,Set<String> roles){
            var options=Set.copyOf(roles);
            return new Rule(message,Set.of(),m->m.values().stream().filter(options::contains).distinct().count()<=1);
        }
    }
    public enum Flow { IN, OUT, BOTH }
    public record Port(String role,String label,Supplier<ItemStack> icon,Flow flow,Function<Direction,Direction> face){
        public Port {Objects.requireNonNull(icon);Objects.requireNonNull(flow);Objects.requireNonNull(face);}
    }
    @FunctionalInterface public interface StatusLines {
        List<Component> read(Level level,BlockPos anchor,Inspection.Result geometry);
    }
    public record Profile(String name,List<Rule> rules,List<Port> ports,
                          BiPredicate<Level,BlockPos> selected,StatusLines status){
        public Profile {
            rules=List.copyOf(rules);ports=List.copyOf(ports);
            if(name.isBlank()) throw new IllegalArgumentException("Empty name");
        }
        public Port port(String role){
            for(var p:ports) if(p.role.equals(role)) return p;
            return null;
        }
    }
    private static final Map<ResourceLocation,Profile> profiles=new HashMap<>();
    private static final Profile EMPTY=new Profile("tsumultiblocks.default",List.of(),List.of(),null,null);
    public static Profile of(Blueprint b){return profiles.getOrDefault(b.id(),EMPTY);}
    public static void register(Entry entry,Profile profile){
        var b=entry.plan();
        var preset=new LinkedHashMap<String,String>();
        var roles=new HashSet<String>();
        for(var c:b.cells()) if(c.kind()==Kind.PART){
            preset.put(c.key(),c.choices().getFirst().role());
            for(var option:c.choices()) roles.add(option.role());
        }
        for(var r:profile.rules) if(!preset.keySet().containsAll(r.cells)||!r.accepts.test(Map.copyOf(preset)))
            throw new IllegalArgumentException("Invalid preset: "+r.translationKey);
        for(var p:profile.ports) if(!roles.remove(p.role)) throw new IllegalArgumentException("Unknown or duplicate port "+p.role);
        var groups=OptionalParts.groups(b,profile);
        Multiblocks.put(entry);
        profiles.put(b.id(),profile);
        OptionalParts.remember(b,groups);
    }

    /** Do not resolve ties by registration order. A consumer selection wins over a local preview. */
    public static <T> Optional<T> resolve(List<T> options,Predicate<T> selected,T manual,Predicate<T> valid){
        var fixed=options.stream().filter(selected).toList();
        if(!fixed.isEmpty()) return fixed.size()==1?Optional.of(fixed.getFirst()):Optional.empty();
        if(manual!=null&&options.contains(manual)) return Optional.of(manual);
        if(options.size()==1) return Optional.of(options.getFirst());
        var matches=options.stream().filter(valid).limit(2).toList();
        return matches.size()==1?Optional.of(matches.getFirst()):Optional.empty();
    }
    public static boolean valid(Blueprint b,Map<String,String> roles){
        if(of(b).rules().isEmpty() && b.cells().stream().anyMatch(c->c.airOption()!=null)) return false;
        int parts=0;
        for(var c:b.cells()) if(c.kind()==Kind.PART){
            parts++;
            if(c.option(roles.get(c.key()))==null) return false;
        }
        if(roles.size()!=parts) return false;
        return satisfies(b,roles);
    }
    private static boolean satisfies(Blueprint b,Map<String,String> roles){
        for(var l:b.limits()){
            long n=roles.values().stream().filter(l.role()::equals).count();
            if(n<l.min()||n>l.max()) return false;
        }
        var snapshot=Map.copyOf(roles);
        return of(b).rules.stream().allMatch(r->r.accepts.test(snapshot));
    }

    /** Bounded search over variable positions only. Never return an unchecked proposal. */
    public static Optional<Map<String,String>> complete(Blueprint b,Map<String,String> fixed,Map<String,String> preferred){
        if(of(b).rules().isEmpty() && b.cells().stream().anyMatch(c->c.airOption()!=null)) return Optional.empty();
        var values=new LinkedHashMap<String,String>();
        var vars=new ArrayList<Cell>();
        for(var c:b.cells()) if(c.kind()==Kind.PART){
            var role=fixed.get(c.key());
            if(role!=null&&c.option(role)==null) return Optional.empty();
            var pick=role==null?preferred.get(c.key()):role;
            values.put(c.key(),pick!=null&&c.option(pick)!=null?pick:c.choices().getFirst().role());
            if(role==null&&c.choices().size()>1) vars.add(c);
        }
        if(!values.keySet().containsAll(fixed.keySet())) return Optional.empty();
        if(satisfies(b,values)) return Optional.of(Map.copyOf(values));
        // Try single repairs first, including a port away from the recommended position.
        int budget=512;
        for(var c:vars){
            var before=values.get(c.key());
            for(var o:c.choices()){
                if(--budget<0) return Optional.empty();
                values.put(c.key(),o.role());
                if(satisfies(b,values)) return Optional.of(Map.copyOf(values));
            }
            values.put(c.key(),before);
        }
        for(var c:vars) values.put(c.key(),c.choices().getFirst().role());
        if(satisfies(b,values)) return Optional.of(Map.copyOf(values));
        int[] cursor=new int[vars.size()];
        while(budget-->0){
            int i=0;
            for(;i<vars.size();i++){
                var c=vars.get(i);
                cursor[i]=(cursor[i]+1)%c.choices().size();
                values.put(c.key(),c.choices().get(cursor[i]).role());
                if(cursor[i]!=0) break;
            }
            if(i==vars.size()) break;
            if(satisfies(b,values)) return Optional.of(Map.copyOf(values));
        }
        return Optional.empty();
    }
}
