package su.tactics.tsupollution.observe.client;

import java.util.HashMap;
import java.util.Map;
import su.tactics.tsupollution.observe.Cloud;

/** Cell values are samples at chunk centres. Retain at most two complete frames. */
final class AirGrid {
    private Map<Long,Float> old=Map.of(), current=Map.of();
    private int age;
    private static long key(int x,int z){return ((long)x<<32)|(z&0xffffffffL);}
    void accept(Cloud cloud) {
        old=current;current=new HashMap<>();age=0;
        for(var c:cloud.tiles())current.put(key(c.x(),c.z()),c.value());
    }
    void tick(){if(age<40 && ++age==40)old=Map.of();}
    void clear(){old=current=Map.of();age=0;}
    private double value(int x,int z) {
        long k=key(x,z); double b=current.getOrDefault(k,0f);
        if(age>=40)return b;
        double a=old.getOrDefault(k,0f);return a+(b-a)*age/40.;
    }
    double sample(double blockX,double blockZ) {
        double x=blockX/16-.5,z=blockZ/16-.5;
        int i=(int)Math.floor(x),j=(int)Math.floor(z);
        double u=x-i,v=z-j;
        return (value(i,j)*(1-u)+value(i+1,j)*u)*(1-v)+(value(i,j+1)*(1-u)+value(i+1,j+1)*u)*v;
    }
    // Thin background at low concentrations; reserve most contrast for heavy pollution.
    static double strength(double c){return .4*(c/(c+22.))+.6*(c/(c+180.));}
    static double coverage(double c){return c/(c+22.);}
}
