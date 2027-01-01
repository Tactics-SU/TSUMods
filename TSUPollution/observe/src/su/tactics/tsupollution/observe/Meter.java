package su.tactics.tsupollution.observe;

import java.util.Locale;
import su.tactics.tsupollution.Pollution;

/** Server-only, dimension-local counters. No per-machine keys, players or coordinates. */
public final class Meter {
    public enum Source { BURN, SMELT, MEK, MI, EI, GENERATOR }
    private static final Source[] SOURCES = Source.values();
    public static final int PERIOD = 1200;
    private final Window life = new Window(), minute = new Window();
    private String previous = "no complete minute";

    /** Each operation is a confirmed burn/progress tick or energy debit, not a unique machine. */
    public void add(Source source, double dose, long units) {
        life.add(source,dose,units);
        minute.add(source,dose,units);
    }
    public void sent(int bytes) {
        life.bytes+=bytes; minute.bytes+=bytes; life.frames++;minute.frames++;
    }
    public void step(Pollution field, Pollution.Balance balance, long elapsedNanos) {
        int cells=field.storage().cells();
        life.update(balance,field.peak(),cells,elapsedNanos);
        minute.update(balance,field.peak(),cells,elapsedNanos);
    }
    public String closeMinute(Pollution field) {
        previous=minute.describe(field);
        minute.clear();
        return previous;
    }
    public String last() { return previous; }
    public String total(Pollution field) { return life.describe(field); }
    public double dose(Source s) { return life.dose[s.ordinal()]; }
    public long units(Source s) { return life.units[s.ordinal()]; }
    public long calls(Source s) { return life.calls[s.ordinal()]; }
    public long[] snapshot() {
        long[] result=new long[Window.SIZE*2];
        life.write(result,0); minute.write(result,Window.SIZE);
        return result;
    }
    public void restore(long[] saved,String last) {
        if(saved.length!=Window.SIZE*2)throw new IllegalArgumentException("meter version");
        life.read(saved,0);minute.read(saved,Window.SIZE); previous=last;
    }

    // Leave meter1 byte-compatible in both directions. Keep debug counts in a sidecar.
    public long[] consumedSnapshot() {
        return new long[]{Double.doubleToLongBits(life.consumed),Double.doubleToLongBits(minute.consumed)};
    }
    public void restoreConsumed(long[] data) {
        if(data.length!=2)throw new IllegalArgumentException("consumed meter version");
        life.consumed=Double.longBitsToDouble(data[0]);minute.consumed=Double.longBitsToDouble(data[1]);
    }
    public long[] generatorSnapshot() {
        long[] out=new long[6]; life.writeGenerator(out,0); minute.writeGenerator(out,3); return out;
    }
    public void restoreGenerator(long[] saved) {
        if(saved.length!=6)throw new IllegalArgumentException("generator meter version");
        life.readGenerator(saved,0); minute.readGenerator(saved,3);
    }
    public void adjust(double added,double removed) {
        life.added+=added; minute.added+=added;
        life.removed+=removed; minute.removed+=removed;
    }
    public long[] adminSnapshot() {
        return new long[]{Double.doubleToLongBits(life.added),Double.doubleToLongBits(life.removed),
                Double.doubleToLongBits(minute.added),Double.doubleToLongBits(minute.removed)};
    }
    public void restoreAdmin(long[] data) {
        if(data.length!=4)throw new IllegalArgumentException("admin meter version");
        life.added=Double.longBitsToDouble(data[0]); life.removed=Double.longBitsToDouble(data[1]);
        minute.added=Double.longBitsToDouble(data[2]); minute.removed=Double.longBitsToDouble(data[3]);
    }
    private static final class Window {
        double added,removed,consumed;
        static final int LEGACY=Source.GENERATOR.ordinal(), SIZE=LEGACY*3+12;
        void writeGenerator(long[] out,int n) {
            out[n]=calls[LEGACY];out[n+1]=units[LEGACY];out[n+2]=Double.doubleToLongBits(dose[LEGACY]);
        }
        void readGenerator(long[] in,int n) {
            calls[LEGACY]=in[n];units[LEGACY]=in[n+1];dose[LEGACY]=Double.longBitsToDouble(in[n+2]);
        }
        final long[] calls=new long[SOURCES.length],units=new long[SOURCES.length];
        final double[] dose=new double[SOURCES.length];
        double environment,decay,rain,peak,error;
        long steps,ns,maxNs,frames,bytes,maxCells,overBudget;
        void add(Source s,double amount,long raw) {
            int i=s.ordinal();calls[i]++;units[i]+=raw;dose[i]+=amount;
        }
        void update(Pollution.Balance b,double top,int cells,long cost) {
            consumed+=b.consumed();
            environment+=b.environment(); decay+=b.decay();rain+=b.rain();
            peak=Math.max(peak,top);error=Math.max(error,Math.abs(b.error()));
            steps++;ns+=cost;maxNs=Math.max(maxNs,cost);maxCells=Math.max(maxCells,cells);
            if(cost>1_000_000)overBudget++;
        }
        String describe(Pollution p) {
            var text=new StringBuilder("t=").append(p.elapsed());
            for(Source s:SOURCES){
                int i=s.ordinal();text.append(' ').append(s).append('=').append(String.format(Locale.ROOT,"%.5f",dose[i]))
                        .append('/').append(calls[i]).append('/').append(units[i]);
            }
            if(consumed!=0)text.append(" consumed=").append(consumed);
            if(added!=0 || removed!=0)text.append(" adminAdd=").append(added).append(" adminClear=").append(removed);
            return text.append(String.format(Locale.ROOT,
                    " air=%.4f pending=%.4f ground=%.4f decay=%.4f rain=%.4f cells=%d maxCells=%d peak=%.4f err=%.2g steps=%d avg_us=%.2f max_us=%.2f gt1ms=%d frames=%d payload_B=%d",
                    p.total(),p.pending(),environment,decay,rain,p.storage().cells(),maxCells,peak,error,steps,
                    ns/1000./Math.max(1,steps),maxNs/1000.,overBudget,frames,bytes)).toString();
        }
        void write(long[] out,int n) {
            for(int i=0;i<LEGACY;i++) {out[n++]=calls[i];out[n++]=units[i];out[n++]=Double.doubleToLongBits(dose[i]);}
            out[n++]=Double.doubleToLongBits(environment);out[n++]=Double.doubleToLongBits(decay);
            out[n++]=Double.doubleToLongBits(rain);out[n++]=Double.doubleToLongBits(peak);out[n++]=Double.doubleToLongBits(error);
            out[n++]=steps;out[n++]=ns;out[n++]=maxNs;out[n++]=frames;out[n++]=bytes;out[n++]=maxCells;out[n]=overBudget;
        }
        void read(long[] in,int n) {
            for(int i=0;i<LEGACY;i++){calls[i]=in[n++];units[i]=in[n++];dose[i]=Double.longBitsToDouble(in[n++]);}
            environment=Double.longBitsToDouble(in[n++]);decay=Double.longBitsToDouble(in[n++]);
            rain=Double.longBitsToDouble(in[n++]);peak=Double.longBitsToDouble(in[n++]);error=Double.longBitsToDouble(in[n++]);
            steps=in[n++];ns=in[n++];maxNs=in[n++];frames=in[n++];bytes=in[n++];maxCells=in[n++];overBudget=in[n];
        }
        void clear(){consumed=added=removed=0;read(new long[SIZE],0);readGenerator(new long[3],0);}
    }
}
