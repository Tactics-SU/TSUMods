package tsu.geology.sim;
import java.util.*;
import static tsu.geology.sim.Sounding.*;
import static tsu.geology.sim.Industrial.*;
import static java.lang.Math.*;
import tsu.geology.Starter;

/** Route chooses only from copied cells and meter readings; score against actual owners afterwards. */
public class Walk {
    record Result(String status,int x,int z,int depth,int empty,int meters,int center,int peak){}
    static Result search(Sounding s,int m){return search(s,choose(s,m));}
    static Cell choose(Sounding s,int m){
        Cell goal=null;int strongest=0;
        for(var c:s.sheet){
            if(hypot(c.x(),c.z())<896)continue;
            int score=m==3?abs(c.values()[best(c.values())]):m==2?-c.values()[2]:c.values()[m];
            if(score>strongest){strongest=score;goal=c;}
        }
        return goal;
    }
    static Result search(Sounding s,Cell goal){
        if(goal==null)return new Result("noCell",0,0,0,0,0,0,0);
        int x=goal.x(),z=goal.z(),px=x,pz=z,meters=(int)round(hypot(x,z));
        int center=s.measure(x,z,0).power(),peak=center;int sign=1;
        for(int dz:new int[]{0,48,-48}){
            for(int i=-80;i<=80;i+=8){int a=goal.x()+sign*i,b=goal.z()+dz;
                meters+=round(hypot(px-a,pz-b));px=a;pz=b;
                int score=s.measure(a,b,0).power();if(score>peak){x=a;z=b;peak=score;}
            }
            sign=-sign;
        }
        if(peak==0)return new Result("silent",x,z,0,0,meters,center,peak);
        meters+=round(hypot(px-x,pz-z));int empty=0;
        for(int depth:new int[]{0,8,16,24}){
            if(!s.hammer(x,z,depth).isEmpty())return new Result(depth==0?"surface":"pit",x,z,depth,empty,meters,center,peak);
            empty++;
        }
        return new Result("unconfirmed",x,z,24,empty,meters,center,peak);
    }
    static String owners(Industrial w,Result r){
        var names=new TreeSet<String>();int y=w.surface(r.x,r.z)-r.depth;
        for(int i=(r.x-10)>>4;i<=(r.x+10)>>4;i++)for(int j=(r.z-10)>>4;j<=(r.z+10)>>4;j++)
            for(var b:w.chunk(i,j))if(abs(b.x()-r.x)<=10&&abs(b.z()-r.z)<=10&&abs(b.y()-y)<=10)
                names.add(Starter.is(b.owner().d)?"starter":b.owner().d.family().name());
        if(names.isEmpty())throw new AssertionError(r);return String.join("+",names);
    }
    public static void main(String[] args)throws Exception{
        for(var mode:List.of(Mode.CONTROL,Mode.PLANE))for(String preset:Control.MODES){
            var totals=new TreeMap<String,Integer>();var families=new TreeMap<String,Integer>();
            int empty=0,zeros=0,low=0,meters=0,cells=0;
            for(int seed=42;seed<82;seed++){
                var w=new Industrial(seed,preset,mode,0,0);var s=new Sounding(w);
                for(int m=0;m<4;m++){
                    var r=search(s,m);totals.merge(r.status,1,Integer::sum);
                    if(r.status.equals("noCell"))continue;
                    cells++;meters+=r.meters;empty+=r.empty;if(r.center==0)zeros++;if(r.peak<10)low++;
                    if(r.status.equals("pit")||r.status.equals("surface")){
                        String family=owners(w,r);if(mode==Mode.PLANE&&!families.containsKey(family))System.out.println(preset+" seed="+seed+" "+METHODS[m]+" "+family+" "+r);
                        families.merge(family,1,Integer::sum);
                    }
                }
            }
            System.out.printf("%s %s cells=%d centerZero=%d below10=%d empty=%d meanMeters=%d %s %s%n",mode.name(),preset,cells,zeros,low,empty,meters/max(1,cells),totals,families);
        }
    }
}
