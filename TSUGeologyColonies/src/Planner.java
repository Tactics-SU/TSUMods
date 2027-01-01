package su.tactics.geocolonies;

import java.util.*;

/** No world access. Each floor has its own MineColonies grid origin. */
public final class Planner {
    public record Point(int x,int z) {
        long distance(Point p) { return Math.abs((long)x-p.x)+Math.abs((long)z-p.z); }
        private static int snap(int coord,int origin) {
            return Math.toIntExact(origin+7*Math.floorDiv((long)coord-origin+3,7));
        }
        Point onGrid(Point origin) { return new Point(snap(x,origin.x),snap(z,origin.z)); }
    }
    /** source is retained verbatim only for a v1 document. */
    public record Target(Point min,Point max,int bottom,int top,int priority,String source) {
        public Target {
            if (min.x>max.x || min.z>max.z || bottom>top || bottom< -64 || top>319
                || min.x< -30000000 || min.z< -30000000 || max.x>30000000 || max.z>30000000
                || source!=null && (!source.startsWith("+") || source.length()>128))
                throw new IllegalArgumentException("zone bounds");
        }
        boolean legacy() { return source!=null; }
        boolean bearing() { return legacy() && source.startsWith("+?"); }
        boolean probe() { return legacy() || priority<=1; }
        Point center() { return new Point(Math.floorDiv(min.x+max.x,2),Math.floorDiv(min.z+max.z,2)); }
        long maxCells() {
            return probe()?1:((max.x-min.x+6L)/7+1)*((max.z-min.z+6L)/7+1);
        }
    }
    public record Face(Point from,Point to) {}
    public record Floor(int y,List<Face> faces,Set<Point> built) {}
    public enum Action { SHAFT, NODE, FINISHED, BLOCKED, NEED_DEPTH }
    public record Step(Action action,int y,Face face,boolean junction,Target target) {}
    private record Demand(Target zone,int offset) {}
    private record Choice(Step step,long cost,long bearing) {
        boolean beats(Choice other) {
            if (other==null) return true;
            if (step.target.priority!=other.step.target.priority)
                return step.target.priority>other.step.target.priority;
            if (cost!=other.cost) return cost<other.cost;
            if (bearing!=other.bearing) return bearing<other.bearing;
            if (step.y!=other.step.y) return step.y<other.step.y;
            var a=step.face.to; var b=other.step.face.to;
            if (!a.equals(b)) return a.x!=b.x?a.x<b.x:a.z<b.z;
            return !step.junction && other.step.junction;
        }
    }
    private static Demand preferred(Demand a,Demand b) {
        if (a.zone.priority!=b.zone.priority) return a.zone.priority>b.zone.priority?a:b;
        return a.offset<=b.offset?a:b;
    }
    private static long bearing(Point p,List<Target> signals) {
        long nearest=Long.MAX_VALUE;
        for (var s:signals) nearest=Math.min(nearest,p.distance(s.min));
        return nearest;
    }
    public static Step choose(List<Target> targets,List<Floor> floors,int limit) {
        return choose(targets,floors,limit,true);
    }
    public static Step choose(List<Target> targets,List<Floor> floors,int limit,boolean shaftAllowed) {
        var levels=new TreeMap<Integer,Floor>();
        for (var f:floors) if (f.y>=limit) levels.put(f.y+1,f);
        var signals=targets.stream().filter(Target::bearing).toList();
        var byLevel=new TreeMap<Integer,List<Demand>>();
        Integer shaftPriority=null;
        boolean restricted=false,blocked=false;
        for (var t:targets) {
            if (t.bearing() && signals.size()!=targets.size()) continue;
            if (t.top<limit) { restricted=true; continue; }
            int lo=Math.max(t.bottom,limit), hi=t.top;
            if (t.probe()) {
                lo=hi=t.bearing() && !levels.isEmpty()?levels.lastKey():Math.max(limit,Math.floorDiv(t.bottom+t.top,2));
            } else if (t.bottom<limit) restricted=true;
            // Project the whole interval onto nearest actual horizons. Aggregate Y before expanding X/Z.
            if (levels.isEmpty() || lo<levels.firstKey()-3) {
                if (shaftPriority==null || t.priority>shaftPriority) shaftPriority=t.priority;
                if (levels.isEmpty()) continue;
                lo=levels.firstKey()-3;
            }
            for (int y=lo;y<=hi;) {
                Integer below=levels.floorKey(y), above=levels.ceilingKey(y);
                int height=below==null?above:above==null || y-below<=above-y?below:above;
                Integer next=levels.higherKey(height);
                int end=next==null?hi:Math.min(hi,Math.floorDiv(height+next,2));
                int offset=Math.max(0,Math.max(y-height,height-end));
                byLevel.computeIfAbsent(height,k->new ArrayList<>()).add(new Demand(t,offset));
                y=end+1;
            }
        }
        Choice best=null;
        for (var entry:byLevel.entrySet()) {
            var floor=levels.get(entry.getKey());
            if (floor.built.isEmpty()) { blocked=true; continue; }
            Point origin=floor.built.iterator().next();
            var pending=new HashMap<Point,Demand>();
            for (var demand:entry.getValue()) {
                var t=demand.zone;
                var first=(t.probe()?t.center():t.min).onGrid(origin);
                var last=t.probe()?first:t.max.onGrid(origin);
                for (int x=first.x;x<=last.x;x+=7) for (int z=first.z;z<=last.z;z+=7) {
                    var cell=new Point(x,z);
                    if (!floor.built.contains(cell)) pending.merge(cell,demand,Planner::preferred);
                }
            }
            for (var cell:pending.entrySet()) {
                var goal=cell.getKey(); var d=cell.getValue();
                if (best!=null && best.step.target.priority>d.zone.priority) continue;
                boolean found=false;
                for (var face:floor.faces) {
                    var p=face.to;
                    long distance=p.distance(goal);
                    if (distance>=face.from.distance(goal)) continue;
                    found=true;
                    boolean turn=p.x==face.from.x?p.z==goal.z:p.x==goal.x;
                    long cost=distance*4+(turn?2:0)+d.offset;
                    if (best!=null && best.step.target.priority==d.zone.priority && cost>best.cost) continue;
                    var step=new Step(Action.NODE,floor.y,face,turn,d.zone);
                    var choice=new Choice(step,cost,bearing(p,signals));
                    if (choice.beats(best)) best=choice;
                }
                if (!found) blocked=true;
            }
        }
        if (best!=null && (!shaftAllowed || shaftPriority==null || best.step.target.priority>=shaftPriority))
            return best.step;
        return new Step(shaftPriority!=null?Action.SHAFT:blocked?Action.BLOCKED:
            restricted?Action.NEED_DEPTH:Action.FINISHED,0,null,false,null);
    }
}
