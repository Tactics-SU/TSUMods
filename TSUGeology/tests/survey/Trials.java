package tsu.geology.mod;
import java.util.*;
import static tsu.geology.mod.Physics.*;
import static tsu.geology.mod.Basin.Point;

/** No model access in ranking. First useful line = at least eight ore blocks. */
class Trials {
    static boolean coarse;
    enum Strategy { RANDOM,NEAR_GR,GR,MAG,EM,MIX,LOCAL,SEIS }
    static class Stats {
        int runs,first,hits,holes,ore,span,cover,seconds;long fe;double path;
        void report(Strategy s){double n=runs,h=Math.max(1,hits);
            System.out.printf(Locale.ROOT,"%-8s %3d %3d %3d %4.2f %5.1f %5.1f %5.1f %5.0f %5.0f %7.0f%n",s,runs,first,hits,holes/n,ore/h,span/h,cover/h,path/n,seconds/n,fe/n);}
    }
    static Sheet scan(Physics f,Point p,Method m,boolean local){
        var a=new Setup(m,local?256:1536,local?16:coarse?256:128,local?16:coarse?160:96,Band.ALL,1,Scale.TANH);
        var j=new Station(f,p,a,0,360,local?240:1080,1,1,0);j.advance(j.duration);return j.sheet;
    }
    static double signal(Sheet s,Point p){return Math.abs(Math.round(s.setup.display(s.samples.get(p).raw())));}
    static double score(List<Sheet> sheets,Point p){double best=0;for(var s:sheets)best=Math.hypot(best,signal(s,p));return best;}
    static List<Point> targets(List<Sheet> sheets,Strategy st,long seed){
        var s=sheets.getFirst();var candidates=new ArrayList<>(s.samples.keySet());
        if(st==Strategy.RANDOM)Collections.shuffle(candidates,new Random(seed));
        else if(st==Strategy.NEAR_GR){int d=s.setup.step();candidates.removeIf(p->{double v=signal(s,p);if(v==0)return true;
            for(int i=-1;i<=1;i++)for(int j=-1;j<=1;j++){var q=p.move(d*i,d*j);if(s.samples.containsKey(q)&&signal(s,q)>v)return true;}return false;});}
        else candidates.sort(Comparator.comparingDouble((Point p)->score(sheets,p)).reversed());
        var selected=new ArrayList<Point>();for(var p:candidates)if(selected.stream().noneMatch(q->q.distance(p)<240)){selected.add(p);if(selected.size()==3)break;}
        return selected;
    }
    public static void main(String[] args)throws Exception{
        int count=Integer.parseInt(args[0]);coarse=args.length>1&&args[1].equals("coarse");
        for(boolean edge:new boolean[]{false,true}){
            var stats=new EnumMap<Strategy,Stats>(Strategy.class);Set<String> families=new TreeSet<>();
            for(int seed=42;seed<42+count;seed++){
                var b=new Basin(null,seed,edge);var f=new Physics(b);var gr=scan(f,b.home,Method.GR,false);
                var mag=scan(f,b.home,Method.MAG,false);var em=scan(f,b.home,Method.EM,false);
                for(var st:Strategy.values()){
                    var a=stats.computeIfAbsent(st,k->new Stats());a.runs++;var prev=b.home;
                    var sheets=switch(st){case MAG->List.of(mag);case EM->List.of(em);case MIX,LOCAL,SEIS->List.of(gr,mag,em);default->List.of(gr);};
                    int cost=switch(st){case RANDOM->0;case MAG->320;case EM->960;case GR,NEAR_GR->640;default->1920;};
                    int time=cost==0?0:1080,energy=cost*1080,attempt=0;
                    for(var center:targets(sheets,st,seed)){
                        var p=center;double path=prev.distance(center);
                        if(st==Strategy.LOCAL||st==Strategy.SEIS){boolean seis=st==Strategy.SEIS;
                            var detail=seis?List.of(scan(f,p,Method.SEIS,true)):List.of(scan(f,p,Method.MAG,true),scan(f,p,Method.EM,true),scan(f,p,Method.GR,true));
                            var next=detail.getFirst().samples.keySet().stream().max(Comparator.comparingDouble(q->score(detail,q))).orElseThrow();
                            path+=p.distance(next);p=next;time+=240;energy+=240*(seis?2400:1920);
                        }
                        time+=120+(int)Math.ceil(path/5);energy+=100000;
                        if(time>5400||energy>4200000)throw new AssertionError("budget");
                        a.path+=path;prev=p;attempt++;a.holes++;var c=Drilling.drill(f,p);
                        if(c.ores().size()>=8){if(attempt==1)a.first++;a.hits++;a.ore+=c.ores().size();a.span+=c.span();a.cover+=c.cover();families.add(b.at(p).site.family().name());break;}
                    }
                    a.seconds+=time;a.fe+=energy;
                }
            }
            System.out.println("edge="+edge+" families="+families.size()+"\nstrategy   N  #1  #3 holes   ore  span cover  path     s      FE");stats.forEach((s,a)->a.report(s));
        }
    }
}
