package tsu.geology.mod;

import java.util.*;
import java.util.stream.IntStream;
import net.minecraft.nbt.CompoundTag;

/** A station holds a single sheet. New geometry always gets a new identity. */
final class RunSheet {
    static final int UNKNOWN=-128,MASK=-127;
    static final int[] ANGLES={360,180,90,45};
    final FieldTuning.Grid grid;
    final int method,gain;
    final boolean local;
    final UUID id;
    final byte[] values;
    final int[] depth;
    int sector,azimuth,cursor,elapsed,duration;
    int[] order;
    boolean run,fast;
    FieldKernel.Job job;
    long lastPulse;

    RunSheet(FieldTuning t,int method,boolean local){
        this(local?t.local():t.regional(),method,local,(int)Math.round(t.methods().get(method).gain()*100),UUID.randomUUID());
    }
    private RunSheet(FieldTuning.Grid grid,int method,boolean local,int gain,UUID id){
        this.grid=grid;this.method=method;this.local=local;this.gain=gain;this.id=id;
        values=new byte[grid.side()*grid.side()];Arrays.fill(values,(byte)UNKNOWN);
        depth=new int[method==3?values.length:0];Arrays.fill(depth,-1);select(0,0);
    }
    int dx(int i){return (i%grid.side()-grid.half())*grid.step();}
    int dz(int i){return (i/grid.side()-grid.half())*grid.step();}
    private int dist(int i){return dx(i)*dx(i)+dz(i)*dz(i);}
    boolean includes(int i){
        if(dist(i)>grid.radius()*grid.radius())return false;
        return dist(i)==0||sector==0||Math.abs(Math.IEEEremainder(Math.toDegrees(Math.atan2(dx(i),-dz(i)))-azimuth*45,360))<=ANGLES[sector]/2.;
    }
    void cancel(){if(job!=null)job.cancel();job=null;}
    void select(int sector,int azimuth){
        cancel();this.sector=sector;this.azimuth=azimuth;run=false;elapsed=cursor=0;
        order=IntStream.range(0,values.length).filter(this::includes).boxed().sorted(Comparator.comparingInt(this::dist)).mapToInt(i->i).toArray();
        duration=Math.max(order.length,grid.seconds()*20*ANGLES[sector]/360);skip();
    }
    private int end(int n){return (int)((long)n*duration/order.length);}
    private void skip(){
        while(cursor<order.length&&values[order[cursor]]!=UNKNOWN)cursor++;
        elapsed=end(cursor);if(cursor==order.length)run=false;
    }
    int ticks(){return Math.ceilDiv(duration-elapsed,fast?10:1);}
    int count(){int n=0;for(byte b:values)if(b>=-100)n++;return n;}
    int cost(FieldTuning t){return !run||fast?0:t.methods().get(method).fePerTick();}
    boolean work(FieldTuning t,int energy){return run&&cursor<order.length&&energy>=cost(t);}
    // Fetch asynchronously over server ticks. Never bill a tick spent waiting for a computed response.
    boolean step(FieldKernel k,int x,int z){
        if(!run||cursor==order.length)return false;
        int i=order[cursor];
        if(job==null)job=k.request(x+dx(i),z+dz(i),Response.Method.values()[method],Response.Band.ALL,grid.width());
        int end=end(cursor+1);
        if(elapsed+1>=end&&!job.done)return false;
        elapsed=Math.min(job.done?end:end-1,elapsed+(fast?10:1));
        if(elapsed==end){
            var r=job.response;values[i]=job.applicable?(byte)Math.round(100*Math.tanh(r.raw()*gain/100.)):(byte)MASK;
            if(method==3&&job.applicable&&Double.isFinite(r.depth()))depth[i]=(int)Math.round(r.depth());
            job=null;cursor++;skip();
        }
        return true;
    }
    CompoundTag save(){
        var t=new CompoundTag();t.putInt("version",2);t.putUUID("id",id);t.putInt("method",method);t.putBoolean("local",local);
        t.putInt("step",grid.step());t.putInt("radius",grid.radius());t.putInt("width",grid.width());t.putInt("seconds",grid.seconds());t.putInt("gain",gain);
        t.putByteArray("values",values.clone());t.putIntArray("depth",depth.clone());t.putInt("sector",sector);t.putInt("azimuth",azimuth);
        t.putBoolean("run",run);t.putBoolean("fast",fast);t.putInt("elapsed",elapsed);t.putLong("pulse",lastPulse);return t;
    }
    static RunSheet load(CompoundTag t){
        int r=t.getInt("radius"),s=t.getInt("step"),w=t.getInt("width"),sec=t.getInt("seconds"),m=t.getInt("method"),g=t.getInt("gain");
        int angle=t.getInt("sector"),az=t.getInt("azimuth");
        if(t.getInt("version")!=2||!t.hasUUID("id")||s<8||s>512||r<s||r>3072||r%s!=0||r/s>32||w<8||w>192||sec<1||sec>86400||m<0||m>3||g<1||g>1000||angle<0||angle>=4||az<0||az>=8)return null;
        var a=new RunSheet(new FieldTuning.Grid(r,s,w,sec),m,t.getBoolean("local"),g,t.getUUID("id"));
        byte[] v=t.getByteArray("values");int[] depths=t.getIntArray("depth");if(v.length!=a.values.length||depths.length!=a.depth.length)return null;
        for(int i=0;i<v.length;i++)if(v[i]>100||v[i]<-100&&v[i]!=MASK&&v[i]!=UNKNOWN)return null;
        for(int d:depths)if(d< -1||d>512)return null;
        System.arraycopy(v,0,a.values,0,v.length);System.arraycopy(depths,0,a.depth,0,depths.length);
        a.select(angle,az);a.fast=t.getBoolean("fast");a.lastPulse=t.getLong("pulse");
        if(a.cursor<a.order.length){a.elapsed=Math.clamp(t.getInt("elapsed"),a.elapsed,a.end(a.cursor+1)-1);a.run=t.getBoolean("run");}
        return a;
    }
}
