package tsu.geology.mod;

import tsu.geology.*;
import java.util.*;

/** Model only. Replace simulator terrain by the same reference column as the engineering atlas. */
final class Forecast {
    record Source(double x,double z,double variance,double strength){}
    final List<Source> sources=new ArrayList<>();
    Forecast(WorldPlan plan,int x,int z,Properties props,int method){
        int pad=Scan.RADIUS+768;
        for(var d:plan.query(x-pad,z-pad,x+pad+1,z+pad+1)){
            var f=d.family();var g=new Geology(f.profile(d.seed()),Starter.is(d));
            double sum=0;int w=f.width(),h=f.length(),nx=Math.min(w,12),nz=Math.min(h,12);
            for(int i=0;i<nx;i++)for(int j=0;j<nz;j++){
                var b=g.body((2*i+1)*w/(2*nx)-w/2,(2*j+1)*h/(2*nz)-h/2,AtlasData.REF);
                if(b.top()>=b.bottom())sum+=(b.top()-b.bottom()+1)*.5*(g.probability(b.top(),AtlasData.REF)+g.probability(b.bottom(),AtlasData.REF));
            }
            var mix=f.ores();double contrast=0;
            for(int i=0;i<mix.ids().size();i++)contrast+=mix.values().get(i)*Double.parseDouble(props.getProperty(mix.ids().get(i),"0,0,0").split(",")[method])/mix.total();
            double spread=.48*128+.22*Math.max(w,h);
            sources.add(new Source(d.x()-x,d.z()-z,spread*spread,sum*w*h/(nx*nz)*contrast/(1+f.cover()/32.0)));
        }
    }
    private Iterator<DeepModel.Site> pending;
    private DeepModel model;
    private int originX,originZ,channel;
    private double scale=42000;
    Forecast(DeepModel model,int x,int z,int method,boolean bodies){
        this.model=model;originX=x;originZ=z;channel=method;scale*=3;
        int pad=Scan.RADIUS+1024;
        pending=bodies?model.query(x-pad,z-pad,x+pad+1,z+pad+1).iterator():Collections.emptyIterator();
    }
    boolean ready(){
        if(pending==null||!pending.hasNext())return true;
        integrate(model.lens(pending.next()),4);
        return !pending.hasNext();
    }
    // One source per open chunk fragment. A mask through the centre may leave two separate peaks.
    void integrate(DeepModel.Lens lens,int step){
        var site=lens.site;var f=site.family();double contrast=f.contrast(channel);
        if(contrast==0)return;
        int x0=site.x()-f.width()/2,z0=site.z()-f.length()/2;
        double width=.48*128+.22*Math.max(f.width(),f.length());
        for(int cx=x0>>4;cx<=(x0+f.width()-1)>>4;cx++)for(int cz=z0>>4;cz<=(z0+f.length()-1)>>4;cz++){
            if(!model.allowed(cx,cz))continue;
            double sum=0,mx=0,mz=0,depth=0;
            int right=Math.min(x0+f.width(),cx*16+16),end=Math.min(z0+f.length(),cz*16+16);
            for(int i=Math.max(x0,cx*16);i<right;i+=step)for(int j=Math.max(z0,cz*16);j<end;j+=step){
                int w=Math.min(step,right-i),h=Math.min(step,end-j),x=i+w/2,z=j+h/2;
                var b=lens.body(x,z);int n=w*h*(1+b.top()-b.bottom());if(n<=0)continue;
                sum+=n;mx+=n*(x-originX);mz+=n*(z-originZ);depth+=n*Math.max(0,lens.anchor-(b.bottom()+b.top())*.5);
            }
            if(sum==0)continue;
            double d=depth/sum,v=width*width+.64*d*d;
            sources.add(new Source(mx/sum,mz/sum,v,sum*f.fill()*.01*contrast*width*width/v/(1+d/32)));
        }
    }
    double at(int i){return signal(Scan.dx(i),Scan.dz(i));}
    double detail(int i){return signal(Detail.x(i),Detail.z(i));}
    private double signal(int dx,int dz){
        double sum=0;
        for(var s:sources){double x=dx-s.x,z=dz-s.z,q=(x*x+z*z)/s.variance;
            if(q<12)sum+=s.strength*Math.exp(-.5*q);}
        return Math.tanh(sum/scale);
    }
}
