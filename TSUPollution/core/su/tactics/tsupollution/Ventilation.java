package su.tactics.tsupollution;

import java.util.*;

/** One server dimension. No world access except through the loaded-only reader. */
public final class Ventilation {
    // Pairs of opposite faces: down/up, north/south, west/east.
    public static final int DOWN=0, UP=1, ALL=63;
    private static final int[] DX={0,0,0,0,-1,1}, DY={-1,1,0,0,0,0}, DZ={0,0,-1,1,0,0};
    public record Pos(int x,int y,int z) {
        public Pos step(int face){return new Pos(x+DX[face],y+DY[face],z+DZ[face]);}
    }
    public enum Kind { UNKNOWN, AIR, CLOSED, DUCT, VENT, PUMP, STACK }
    public record Node(Kind kind,int ports) {
        public boolean open(int face){return (ports & (1<<face))!=0;}
        public boolean outlet(){return kind==Kind.STACK || kind==Kind.PUMP;}
    }
    public static final Node UNKNOWN=new Node(Kind.UNKNOWN,0), AIR=new Node(Kind.AIR,0), CLOSED=new Node(Kind.CLOSED,0);
    @FunctionalInterface public interface Reader { Node read(Pos p); }
    public record Exit(Pos target,int face,boolean leak) {}
    public record Route(List<Exit> exits,boolean incomplete) {
        public Route {exits=List.copyOf(exits);}
    }
    private static final Route LOCAL=new Route(List.of(),false), UNRESOLVED=new Route(List.of(),true);
    private static final int LIMIT=512, MAX_WATCH=32768, MAX_MEMORY=16384;
    private record Cached(long tick,Route route,Set<Pos> watched) {}
    private final Map<Pos,Cached> cache=new LinkedHashMap<>();
    private final Map<Pos,Set<Pos>> watchers=new HashMap<>();
    private int weight;
    // Only edges on proven routes. A disconnection is not evidence that a pump was destroyed.
    private final LinkedHashMap<Pos,Map<Pos,Integer>> history=new LinkedHashMap<>();
    private int edges;

    public void invalidate(Pos changed) {
        var roots=watchers.get(changed);
        if(roots!=null)for(var root:List.copyOf(roots))remove(root);
    }
    public void clearCache(){cache.clear();watchers.clear();weight=0;}
    private void remove(Pos root) {
        var old=cache.remove(root);
        if(old==null)return;
        weight-=old.watched.size();
        for(var p:old.watched){var set=watchers.get(p);set.remove(root);if(set.isEmpty())watchers.remove(p);}
    }
    /** Root is the intake directly above the source. Never walk or search the surrounding terrain. */
    public Route route(Pos root,long tick,Reader reader) {
        var hit=cache.get(root);
        if(hit!=null && tick>=hit.tick && tick-hit.tick<20)return hit.route;
        remove(root);
        var seen=new HashMap<Pos,Node>();
        Route route=search(root,p->seen.computeIfAbsent(p,reader::read));
        while(weight+seen.size()>MAX_WATCH)remove(cache.keySet().iterator().next());
        cache.put(root,new Cached(tick,route,seen.keySet()));
        weight+=seen.size();
        for(var p:seen.keySet())watchers.computeIfAbsent(p,k->new HashSet<>()).add(root);
        return route;
    }
    private Route search(Pos root,Reader read) {
        Node first=read.read(root);
        if(first.kind==Kind.UNKNOWN)return UNRESOLVED;
        if(first.kind==Kind.AIR)remember(root,Map.of());
        if(!first.open(DOWN))return LOCAL;
        var previous=history.getOrDefault(root,Map.of());
        var incoming=new HashMap<Pos,Integer>();
        var queue=new ArrayDeque<Pos>();
        var outlets=new LinkedHashMap<Pos,Exit>();
        var leaks=new LinkedHashMap<Pos,Exit>();
        boolean missing=false,missingHistory=false;
        incoming.put(root,-1);queue.add(root);
        while(!queue.isEmpty()) {
            var p=queue.remove();var node=read.read(p);
            int old=previous.getOrDefault(p,0);
            for(int d=0;d<6;d++) {
                boolean wasConnected=(old & (1<<d))!=0;
                if(!node.open(d) && !wasConnected)continue;
                var q=p.step(d);
                Node neighbor=read.read(q);
                if(neighbor.kind==Kind.UNKNOWN){missing=true;missingHistory|=wasConnected;continue;}
                if(neighbor.kind==Kind.AIR) {
                    if(wasConnected)leaks.putIfAbsent(p,new Exit(p,d,true));
                    else if(d==UP && node.outlet())outlets.put(p,new Exit(p,d,false));
                } else if(node.open(d) && neighbor.open(d^1) && !incoming.containsKey(q)) {
                    if(incoming.size()>=LIMIT)return UNRESOLVED;
                    incoming.put(q,d);queue.add(q);
                }
            }
        }
        // Healthy exhausts take priority. Keep dormant ruptures, including across restart.
        var links=new HashMap<Pos,Integer>();
        for(var exit:outlets.values())trace(exit.target,incoming,links);
        for(var exit:leaks.values()) {
            trace(exit.target,incoming,links);
            links.merge(exit.target,1<<exit.face,(a,b)->a|b);
        }
        // An unrelated unloaded side of the intake must not prevent learning a proven route.
        if(!missingHistory && !links.isEmpty())remember(root,links);
        var chosen=outlets.isEmpty()?leaks:outlets;
        return chosen.isEmpty()?(missing?UNRESOLVED:LOCAL):new Route(List.copyOf(chosen.values()),missing);
    }
    private static void trace(Pos p,Map<Pos,Integer> incoming,Map<Pos,Integer> links) {
        for(int d=incoming.get(p);d>=0;d=incoming.get(p)) {
            p=p.step(d^1);
            int mask=links.getOrDefault(p,0);
            if((mask & (1<<d))!=0)break;
            links.put(p,mask | (1<<d));
        }
    }
    private void remember(Pos root,Map<Pos,Integer> links) {
        var old=history.remove(root);
        if(old!=null)edges-=old.size();
        if(links.isEmpty())return;
        history.put(root,links);edges+=links.size();
        while(edges>MAX_MEMORY)edges-=history.remove(history.keySet().iterator().next()).size();
    }
    public int[] snapshot() {
        int[] data=new int[4*(edges+history.size())];int i=0;
        for(var root:history.entrySet()) {
            var p=root.getKey();data[i++]=p.x;data[i++]=p.y;data[i++]=p.z;data[i++]=root.getValue().size();
            for(var link:root.getValue().entrySet()) {
                p=link.getKey();data[i++]=p.x;data[i++]=p.y;data[i++]=p.z;data[i++]=link.getValue();
            }
        }
        return data;
    }
    public static Ventilation restore(int[] data) {
        var v=new Ventilation();
        if(data.length%4!=0 || data.length>8*MAX_MEMORY)throw new IllegalArgumentException("vent1 length");
        for(int i=0;i<data.length;) {
            var root=new Pos(data[i++],data[i++],data[i++]);int n=data[i++];
            if(n<1 || n>LIMIT || i+4*n>data.length || v.edges+n>MAX_MEMORY || v.history.containsKey(root))throw new IllegalArgumentException("vent1 root");
            var links=new HashMap<Pos,Integer>();
            while(n-->0) {
                var p=new Pos(data[i++],data[i++],data[i++]);int mask=data[i++];
                if(mask<1 || mask>ALL || links.put(p,mask)!=null)throw new IllegalArgumentException("vent1 mask");
            }
            v.remember(root,links);
        }
        return v;
    }
}
