package tsu.geology.mod;
import java.util.*;

/** Compare the time-sliced server implementation against the independent Survey source index. */
class KernelChecks {
    public static void main(String[] args)throws Exception{
        var cfg=FieldTuning.parse(new Properties());
        if(cfg.local().side()!=33||cfg.regional().side()!=13)throw new AssertionError();
        Properties bad=new Properties();bad.setProperty("local.step","9");
        try{FieldTuning.parse(bad);throw new AssertionError();}catch(IllegalArgumentException expected){}
        int checked=0,masked=0;
        for(boolean edge:new boolean[]{false,true}){
            var b=new Basin(null,42,edge);var f=new Physics(b);var game=new FieldKernel(b.model,true);
            var jobs=new LinkedHashMap<FieldKernel.Job,Physics.Sample>();
            for(var method:Physics.Method.values())for(var band:Physics.Band.values())for(int w:new int[]{16,160}){
                var setup=new Physics.Setup(method,1536,256,w,band,1,Physics.Scale.TANH);
                for(int x=-4;x<=4;x++)for(int z=-4;z<=4;z++){
                    var p=new Basin.Point(x*253,z*251);
                    var job=game.request(p.x(),p.z(),Response.Method.valueOf(method.name()),Response.Band.valueOf(band.name()),w);
                    jobs.put(job,f.measure(p,setup));
                }
            }
            for(int i=0;jobs.values().size()>0;i++){
                if(i>100000)throw new AssertionError("queue stalled");game.tick(2000);
                var iter=jobs.entrySet().iterator();while(iter.hasNext()){
                    var e=iter.next();var j=e.getKey();if(!j.done)continue;iter.remove();var s=e.getValue();
                    if((s==null)==j.applicable)throw new AssertionError("mask");
                    if(s==null){masked++;continue;}
                    if(Math.abs(s.raw()-j.response.raw())>1e-9||Double.isNaN(s.depth())!=Double.isNaN(j.response.depth())||Math.abs(s.depth()-j.response.depth())>1e-8)throw new AssertionError("response mismatch");
                    checked++;
                }
            }
        }
        System.out.println("Kernel PASS: readings="+checked+" masked="+masked);
    }
}
