package tsu.geology.sim;
import java.util.*;
import tsu.geology.Starter;
import static tsu.geology.sim.Industrial.*;
import static tsu.geology.sim.Sounding.*;
import static java.lang.Math.*;

/** A field strategy and a separate, retrospective attribution / accessibility audit. */
public class Blind {
    record Trial(Cell goal,Walk.Result route,int depth){}
    static int power(Cell c){return abs(c.values()[best(c.values())]);}
    static Cell weak(Sounding s){
        Cell goal=null;
        outer:for(var c:s.sheet){
            if(hypot(c.x(),c.z())<896||power(c)==0||power(c)>15)continue;
            for(var n:s.sheet)if(abs(n.x()-c.x())<=128&&abs(n.z()-c.z())<=128&&power(n)>power(c))continue outer;
            if(goal==null||power(c)>power(goal))goal=c;
        }
        return goal;
    }
    static Trial walk(Sounding s,int m){
        Cell goal=m==4?weak(s):Walk.choose(s,m);var r=Walk.search(s,goal);
        if(goal==null)return new Trial(null,r,-1);
        if(r.status().equals("surface")||r.status().equals("pit"))return new Trial(goal,r,r.depth());
        // If silent, try the cell centre anyway. Otherwise the route has tested through 24 m.
        for(int depth=r.peak()==0?0:32;depth<=32;depth+=8)
            if(!s.hammer(r.x(),r.z(),depth).isEmpty())return new Trial(goal,r,depth);
        return new Trial(goal,r,-1);
    }
    static Lens target(Sounding s,Cell c,int m){
        int channel=m>=3?best(c.values()):m,sign=Integer.signum(c.values()[channel]);
        return s.sources.stream().max(Comparator.comparingDouble(a->sign*a.contribution(c.x(),c.z(),channel))).orElseThrow().lens();
    }
    static boolean owns(Industrial w,Lens l,Trial t){
        var r=t.route;int x=r.x(),z=r.z(),y=w.surface(x,z)-t.depth;
        for(int i=(x-10)>>4;i<=(x+10)>>4;i++)for(int j=(z-10)>>4;j<=(z+10)>>4;j++)
            for(var b:w.chunk(i,j))if(b.owner()==l&&abs(b.x()-x)<=10&&abs(b.z()-z)<=10&&abs(b.y()-y)<=10)return true;
        return false;
    }
    // Test whether ANY hammer position could reach this body. A negative result is not a route miss.
    static boolean reachable(Industrial w,Lens l){
        var d=l.d;int count=0;
        for(int cx=(d.x()-l.rx)>>4;cx<=(d.x()+l.rx-1)>>4;cx++)for(int cz=(d.z()-l.rz)>>4;cz<=(d.z()+l.rz-1)>>4;cz++){
            int[] roof=new int[256];Arrays.fill(roof,Scene.LOW);
            for(var b:w.chunk(cx,cz))if(b.owner()==l){int k=(b.z()&15)*16+(b.x()&15);roof[k]=max(roof[k],b.y());count++;}
            for(int i=0;i<256;i++)if(roof[i]!=Scene.LOW){
                int x=cx*16+i%16,z=cz*16+i/16;
                if(w.surface(x,z)-roof[i]<=42)return true;
                // Scene height 49..87, cut <=6. A roof outside direct reach is below Y45.
                if(roof[i]<1)continue;
                for(int u=x-10;u<=x+10;u++)for(int v=z-10;v<=z+10;v++)if(w.surface(u,v)-roof[i]<=42)return true;
            }
        }
        Shapes.check(count>0);return false;
    }
    static int line(Industrial w,Lens l,int x,int z){
        int depth=Integer.MAX_VALUE;int top=w.surface(x,z);
        for(var b:w.chunk(x>>4,z>>4))if(b.owner()==l&&b.x()==x&&b.z()==z)depth=min(depth,top-b.y());
        return depth;
    }
    static class Score {
        int n,zero,weak,surface,pit,other,miss,deep,intersect,grid,maxDepth;
        final Set<Lens> distinct=Collections.newSetFromMap(new IdentityHashMap<>());
        void add(Industrial w,Lens l,Trial t,Map<Lens,Boolean> cache){
            n++;if(t.route.peak()==0)zero++;else if(t.route.peak()<10)weak++;
            if(t.depth>=0&&owns(w,l,t)){if(t.depth==0)surface++;else pit++;return;}
            if(t.depth>=0)other++;
            if(cache.computeIfAbsent(l,k->reachable(w,k)))miss++;
            else {
                deep++;distinct.add(l);
                int depth=line(w,l,t.goal.x(),t.goal.z());if(depth!=Integer.MAX_VALUE)intersect++;
                for(int u=-40;u<=40;u+=40)for(int v=-40;v<=40;v+=40)depth=min(depth,line(w,l,t.goal.x()+u,t.goal.z()+v));
                if(depth!=Integer.MAX_VALUE){grid++;maxDepth=max(maxDepth,depth);}
            }
        }
        void report(String id){Shapes.check(n==surface+pit+miss+deep);
            System.out.printf("%s n=%d silent=%d weak=%d surface=%d pit=%d miss=%d tooDeep=%d other=%d centreLine=%d grid=%d maxFirstGrid=%d distinctDeep=%d%n",id,n,zero,weak,surface,pit,miss,deep,other,intersect,grid,maxDepth,distinct.size());}
    }
    public static void main(String[] args)throws Exception{
        for(String preset:Control.MODES){
            var scores=new TreeMap<String,Score>();var old=new TreeMap<String,Integer>();int[] absent=new int[2];
            var examples=new HashSet<String>();
            for(int seed=42;seed<82;seed++){
                var w=new Industrial(seed,preset,Mode.DEEP,0,0);var s=new Sounding(w);var cache=new HashMap<Lens,Boolean>();
                for(int m=0;m<5;m++){
                    var t=walk(s,m);if(m<4)old.merge(t.route.status(),1,Integer::sum);
                    if(t.goal==null){absent[m==4?1:0]++;continue;}
                    var l=target(s,t.goal,m);String label=(m==4?"weak/":"max/")+(Starter.is(l.d)?"starter":l.horizon.name());
                    var score=scores.computeIfAbsent(label,k->new Score());score.add(w,l,t,cache);
                    if(t.depth>=0&&l.horizon==Horizon.BED&&owns(w,l,t))System.out.printf("BED hit seed=%d %s %d/%d terrain=%d pit=%d owner=%d/%d%n",seed,l.d.family().name(),t.route.x(),t.route.z(),w.surface(t.route.x(),t.route.z()),t.depth,l.d.x(),l.d.z());
                    if(examples.add(label))System.out.printf("%s seed=%d m=%d goal=%d/%d forecast=%s %s depth=%d %s ownerHit=%s%n",preset,seed,m,t.goal.x(),t.goal.z(),Arrays.toString(t.goal.values()),label,t.depth,t.route,t.depth>=0&&owns(w,l,t));
                }
            }
            System.out.println(preset+" original route="+old+" noCell max/weak="+Arrays.toString(absent));
            scores.forEach((key,v)->v.report(key));
        }
    }
}
