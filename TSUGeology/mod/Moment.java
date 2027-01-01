package tsu.geology.mod;

/** Cache geometry only: blocks may change between any two readings. */
final class Moment {
    private static final double[] weights=new double[1024];
    static {for(int i=0;i<weights.length;i++){double t=1-Math.sqrt(i)/32;weights[i]=t*t;}}
    private static int min2(int start){int d=Math.clamp(0,start,start+15);return d*d;}
    static boolean intersects(int x,int y,int z){return min2(x)+min2(y)+min2(z)<1024;}
    /** One block visit and one distance weight for all requested contrasts. */
    static final class Reading {
        final int mode;
        private final Moment[] channels;
        Reading(int mode){
            this.mode=mode;channels=mode==Signal.ANY?new Moment[]{new Moment(),new Moment(),new Moment()}:new Moment[]{new Moment()};
        }
        void add(int x,int y,int z,double[] rock){
            int d=x*x+y*y+z*z;if(d>=1024)return;
            double weight=weights[d];
            for(int i=0;i<channels.length;i++)channels[i].accumulate(x,z,weight*rock[mode==Signal.ANY?i:mode]);
        }
        Signal result(boolean complete){
            if(mode!=Signal.ANY)return channels[0].result(mode,complete);
            Signal best=channels[0].result(0,complete);
            for(int i=1;i<channels.length;i++){
                var next=channels[i].result(i,complete);
                if(Math.abs(next.value())>Math.abs(best.value()))best=next;
            }
            return new Signal(mode,best.value(),best.sector(),complete,best.value()==0?Signal.ANY:best.method());
        }
    }
    double sum,east,south;
    void add(int x,int y,int z,double contrast){
        int d=x*x+y*y+z*z;if(d>=1024)return;
        accumulate(x,z,contrast*weights[d]);
    }
    private void accumulate(int x,int z,double w){
        sum+=w;east+=x*w;south+=z*w;
    }
    Signal result(int method,boolean complete){
        double v=sum;
        int value=(int)Math.round(100*v/(Math.abs(v)+160));
        double sign=Math.signum(sum);
        int sector=Math.hypot(east,south)<1e-6?-1:Math.floorMod(Math.round(Math.atan2(-east*sign,south*sign)*4/Math.PI),8);
        return new Signal(method,complete?value:0,complete?sector:-1,complete);
    }
}
