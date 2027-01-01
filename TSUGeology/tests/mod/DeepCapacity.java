package tsu.geology.mod;

import java.util.*;
import static tsu.geology.mod.DeepModel.*;

/** Capacity by area, before erosion or background. Not actual recoverable reserves. */
public final class DeepCapacity {
    public static void main(String[] args){
        int radius=8192,worlds=16;
        var amounts=new TreeMap<String,Double>();
        var counts=new int[4];
        for(int i=0;i<worlds;i++){
            var model=new DeepModel(42+i,-64,"minecraft:overworld",new Mask(Set.of()),Craftoria.families,(x,z)->64);
            for(var site:model.query(-radius,-radius,radius,radius)){
                var lens=model.lens(site);var f=site.family();counts[f.group()]++;
                long volume=0;
                int left=Math.max(-radius,site.x()-f.width()/2),right=Math.min(radius,site.x()+f.width()/2);
                int top=Math.max(-radius,site.z()-f.length()/2),bottom=Math.min(radius,site.z()+f.length()/2);
                for(int x=left;x<right;x+=8)for(int z=top;z<bottom;z+=8){
                    int w=Math.min(8,right-x),h=Math.min(8,bottom-z);
                    var b=lens.body(x+w/2,z+h/2);volume+=(1+b.top()-b.bottom())*w*h;
                }
                for(var p:f.parts())amounts.merge(p.mineral().name(),volume*(f.fill()*.01)*p.weight()/lens.total,Double::sum);
            }
        }
        double chunks=worlds*Math.pow(2*radius/16,2);
        System.out.println("sites per group "+Arrays.toString(counts));
        for(var m:Craftoria.minerals){
            double n=amounts.get(m.name())/chunks;
            System.out.printf(Locale.ROOT,"%s %.3f potential/chunk (%.1f%%) before losses%n",m.name(),n,48100*n/m.abundance());
        }
    }
}
