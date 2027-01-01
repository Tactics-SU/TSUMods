package tsu.geology.sim;

import tsu.geology.Region.Deposit;
import java.io.*;
import java.util.*;
import static java.lang.Math.*;

enum Horizon {
    SHALLOW("Неглубокие"), ZERO("Около Y=0"), BED("У бедрока");
    final String label;
    Horizon(String label){this.label=label;}
    public String toString(){return label;}

    // WorldPlan scales families, preserving their names, but not the configuration keys.
    private static final Map<String,int[]> chances=load();
    private static Map<String,int[]> load(){
        var result=new HashMap<String,int[]>();
        try(var in=Industrial.read("industrial/horizons")){
            var p=new Properties();p.load(in);
            var families=Industrial.config(Industrial.Mode.PLANE).families();
            if(!p.keySet().equals(families.keySet()))throw new IOException("Horizon families");
            for(var entry:families.entrySet()){
                int[] a=Arrays.stream(p.getProperty(entry.getKey()).split(",",-1)).mapToInt(Integer::parseInt).toArray();
                if(a.length!=3||Arrays.stream(a).anyMatch(n->n<0||n>100)||Arrays.stream(a).sum()!=100
                        ||result.put(entry.getValue().name(),a)!=null)throw new IOException(entry.getKey());
            }
        }catch(IOException e){throw new UncheckedIOException(e);}
        return Map.copyOf(result);
    }
    static Horizon draw(Deposit d){
        var a=chances.get(d.family().name());
        int p=new SplittableRandom(d.seed()^0x4be26387cedf5371L).nextInt(100);
        return p<a[0]?SHALLOW:p<a[0]+a[1]?ZERO:BED;
    }

    // Bound the lowest point of the entire tilted ellipsoid, not each column separately.
    int roof(Deposit d,double sx,double sz){
        var f=d.family();double half=f.thickness()*.5;
        double tilt=hypot(sx*f.width()*.5,sz*f.length()*.5);
        // 2 blocks for integer trim, rounded tilt and the half-block X/Z origin.
        int safe=Scene.LOW+4+f.thickness()-1+(int)ceil(hypot(half,tilt)-half)+2;
        var rng=new SplittableRandom(d.seed()^0x640ccd731cdad63bL);
        return this==BED?safe+rng.nextInt(4):max(safe,f.thickness()/2+rng.nextInt(-5,6));
    }
}
