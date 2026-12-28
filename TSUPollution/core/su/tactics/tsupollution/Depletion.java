package su.tactics.tsupollution;

import java.io.*;
import java.util.TreeMap;

/** Optional virtual damage per dimension. Profiles remain healthy baselines, never compounded. */
public final class Depletion {
    private static final int MAGIC=0x54534401, HOUR=72000;
    private static final class State {
        double damage, scar;
        long last;
        double at(long tick) {
            return Math.max(scar,damage-.01*Math.max(0L,tick-last)/HOUR);
        }
    }
    private final TreeMap<Long,State> cells=new TreeMap<>();
    private boolean absorption=true;
    public void absorptionDamage(boolean enabled) { absorption=enabled; }
    public int size() {return cells.size();}
    public double damage(int x,int z,long tick) {
        State s=cells.get(Field.key(x,z));return s==null?0:s.at(tick);
    }
    // A little headroom above the transfer threshold for ordinary furnaces.
    static double concentrationStress(double mass) {return Math.clamp((mass-16)/149,0,1);}
    static double doseStress(double mass,double removed,int step) {
        // Actual uptake in units/minute, not the percentage of a possibly tiny capacity.
        double rate=removed*1200/step;
        return Math.clamp((mass-16)/15,0,1)*Math.clamp((rate-.5)/1.5,0,1);
    }
    static double efficiency(double damage) {return 1-.75*damage;}
    double take(int x,int z,double mass,double healthy,long tick,int step) {
        if(healthy==0) return 0;
        long k=Field.key(x,z);
        State s=cells.get(k);
        // Missing transport intervals were clean: every nonempty chunk is visited each step.
        double d=s==null?0:s.at(tick-step);
        double removed=Math.min(mass,healthy*efficiency(d));
        double stress=concentrationStress(mass);
        if(absorption) stress=Math.max(stress,doseStress(mass,removed,step));
        if(s!=null || stress>0) {
            if(s==null) {s=new State();cells.put(k,s);}
            s.damage=Math.min(1,d+.9*stress*step/(4.*HOUR));
            s.scar=Math.max(s.scar,.9*s.damage);s.last=tick;
        }
        return removed;
    }
    public byte[] snapshot() throws IOException {
        var bytes=new ByteArrayOutputStream();
        try(var out=new DataOutputStream(bytes)) {
            out.writeInt(MAGIC);out.writeInt(cells.size());
            for(var e:cells.entrySet()) {
                State s=e.getValue();out.writeLong(e.getKey());out.writeDouble(s.damage);out.writeDouble(s.scar);out.writeLong(s.last);
            }
        }
        return bytes.toByteArray();
    }
    public static Depletion restore(byte[] data,long now) throws IOException {
        var result=new Depletion();
        try(var in=new DataInputStream(new ByteArrayInputStream(data))) {
            if(in.readInt()!=MAGIC)throw new IOException("damage version");
            int n=in.readInt();if(n<0 || 32L*n!=in.available())throw new IOException("damage length");
            for(int i=0;i<n;i++) {
                long key=in.readLong();State s=new State();s.damage=in.readDouble();s.scar=in.readDouble();s.last=in.readLong();
                if(!(0<=s.scar && s.scar<=s.damage && s.damage<=1 && s.last>=0 && s.last<=now) || result.cells.put(key,s)!=null)
                    throw new IOException("damage entry");
            }
        }
        return result;
    }
}
