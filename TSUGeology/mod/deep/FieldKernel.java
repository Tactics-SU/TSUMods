package tsu.geology.mod;

import java.util.*;

/** Server thread only. No level or chunk handles. Share sampled lenses across all stations. */
final class FieldKernel {
    private record Source(int x,int z,int lo,int hi){}
    private final Map<DeepModel.Site,List<Source>> cache=new LinkedHashMap<>(128,.75f,true){
        protected boolean removeEldestEntry(Map.Entry<DeepModel.Site,List<Source>> e){return size()>512;}
    };
    final DeepModel model;
    final boolean bodies;
    private final Queue<Job> queue=new ArrayDeque<>();
    FieldKernel(DeepModel model,boolean bodies){this.model=model;this.bodies=bodies;}
    Job request(int x,int z,Response.Method method,Response.Band band,int width){
        var j=new Job(x,z,new Response(method,band,width));
        if(!j.done)queue.add(j);return j;
    }
    void tick(int micros){
        long start=System.nanoTime();
        for(int i=0;i<256&&!queue.isEmpty()&&System.nanoTime()-start<micros*1000L;i++){
            var j=queue.remove();if(!j.done)j.step();if(!j.done)queue.add(j);
        }
    }
    final class Job {
        final int x,z;
        final Response response;
        final boolean applicable;
        private Iterator<DeepModel.Site> sites;
        private DeepModel.Lens lens;
        private List<Source> cells;
        private int cursor;
        boolean done;
        Job(int x,int z,Response response){
            this.x=x;this.z=z;this.response=response;
            applicable=model.allowed(x>>4,z>>4);done=!applicable||!bodies;
        }
        void cancel(){done=true;}
        // One query, one anchor, or <=128 source cells per quantum. A single noise call is indivisible.
        private void step(){
            int r=response.reach;
            if(sites==null){sites=model.query(x-r,z-r,x+r+1,z+r+1).iterator();return;}
            if(lens==null){
                if(!sites.hasNext()){done=true;return;}
                lens=model.lens(sites.next());cells=cache.get(lens.site);cursor=0;
                if(cells==null)cells=new ArrayList<>();else cursor=-1;
                return;
            }
            var s=lens.site;var f=s.family();int nx=f.width()/8,nz=f.length()/8;
            if(cursor>=0){
                for(int end=Math.min(nx*nz,cursor+128);cursor<end;cursor++){
                    int u=s.x()-f.width()/2+4+8*(cursor/nz),v=s.z()-f.length()/2+4+8*(cursor%nz);
                    if(!model.allowed(u>>4,v>>4))continue;
                    var b=lens.body(u,v);if(b.top()>=b.bottom())cells.add(new Source(u,v,b.bottom(),b.top()));
                }
                if(cursor==nx*nz){cache.put(s,cells);cursor=-1;}return;
            }
            int i=-cursor-1,end=Math.min(i+128,cells.size());
            for(;i<end;i++){
                var c=cells.get(i);response.add(c.x-x,c.z-z,c.lo,c.hi,lens.anchor,64*f.fill()*.01,f);
            }
            cursor=-i-1;if(i==cells.size()){lens=null;cells=null;}
        }
    }
}
