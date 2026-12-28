package tsu.geology.sim;

import tsu.geology.Region;
import tsu.geology.RegionConfig;
import static tsu.geology.sim.Supply.*;
import java.util.*;

/** Paired experiment; the resource selector affects distances and stock, not starter requirements. */
public final class Batch {
    static final class Metrics {
        final List<Double> walk=new ArrayList<>(),haul=new ArrayList<>(),stock=new ArrayList<>();
        int failed;
        void add(List<Field> fields,Settings cfg,int x,int z,String ore) {
            if(!start(fields,cfg,x,z))failed++;
            double a=Double.POSITIVE_INFINITY,b=a,sum=0;
            for(Field f:fields) {
                if(f.amount(ore)<=0)continue;
                double d=f.distance(x,z);
                sum+=f.amount(ore);
                if(ore==null?!f.exposed().isEmpty():f.exposed().contains(ore))a=Math.min(a,d);
                if(f.p().family().kind()!=RegionConfig.Kind.surface)b=Math.min(b,d);
            }
            if(Double.isFinite(a))walk.add(a);
            if(Double.isFinite(b))haul.add(b);
            stock.add(sum/256);
        }
        static String stats(List<Double> values) {
            if(values.isEmpty())return "нет данных";
            values.sort(null);
            int n=values.size();
            return "%.0f / %.0f   (n=%d)".formatted((values.get((n-1)/2)+values.get(n/2))/2,values.get((int)Math.ceil(.9*n)-1),n);
        }
        String report(String name) {
            return "\n%s\n  Без стартового набора: %d из %d\n  Выход, м: %s\n  Пром. или глубинное, м: %s\n  Оценка блоков/км²: %s  среднее %.0f\n"
                    .formatted(name,failed,stock.size(),stats(walk),stats(haul),stats(stock),stock.stream().mapToDouble(v->v).average().orElse(0));
        }
    }
    static String run(RegionConfig c,Settings cfg,long first,int x,int z,String ore) {
        Metrics[] results={new Metrics(),new Metrics()};
        for(int i=0;i<cfg.seeds();i++) {
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            long seed=first+i;
            var raw=new Region(c,seed).query(-8000,-8000,8000,8000);
            for(int j=0;j<2;j++)results[j].add(fields(raw,seed,cfg.presets().get(j)),cfg,x,z,ore);
        }
        String header="Seed %d … %d, база (%d, %d), ресурс: %s\nСтарт: выходы %s в %d м. Все классы, только окно карты.\nМедиана / P90; n — число миров с данными.\n"
                .formatted(first,first+cfg.seeds()-1,x,z,ore==null?"все":ore,String.join(" + ",cfg.starters()),cfg.walk());
        if(clipped(x,z,cfg.walk()))header+="Внимание: стартовый круг выходит за край.\n";
        return header+results[0].report(cfg.presets().get(0).name())+results[1].report(cfg.presets().get(1).name());
    }
    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless","true");
        String path=args.length==0?null:args[0];var c=Regional.load(path);
        if(args.length==3 || args.length>4)throw new IllegalArgumentException("[profile [ore|all [x z]]]");
        String ore=args.length>1 && !args[1].equals("all")?args[1]:null;
        int x=args.length==4?Integer.parseInt(args[2]):0,z=args.length==4?Integer.parseInt(args[3]):0;
        if(x< -8000 || x>=8000 || z< -8000 || z>=8000)throw new IllegalArgumentException("База вне карты");
        long t=System.nanoTime();
        System.out.print(run(c,Settings.load(path),c.seed(),x,z,ore));
        System.out.printf("%.2f s%n",(System.nanoTime()-t)*1e-9);
    }
}
