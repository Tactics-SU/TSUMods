package tsu.geology.mod;

/** A short mechanical recoil, in ticks. Simultaneous sources take the maximum, not a sum. */
final class Impact {
    static final int LENGTH=8;
    static double gain(double distance){
        double v=Math.clamp(1-distance/32,0,1);
        return v*v*(3-2*v);
    }
    static double envelope(double age){
        if(age<0||age>=LENGTH)return 0;
        double t=1-age/LENGTH;return t*t;
    }
    static double lift(double age){
        return .14*envelope(age)*Math.abs(Math.sin(age*1.35));
    }
    private long start=-1;
    private double power;
    void strike(long tick,double strength){
        if(strength<=0)return;
        if(start<0||tick<start||tick-start>=LENGTH){start=tick;power=strength;}
        else power=Math.max(power,strength);
    }
    double amplitude(double now){return start<0?0:power*envelope(now-start);}
    double phase(double now){return (now-start)*2.1;}
}
