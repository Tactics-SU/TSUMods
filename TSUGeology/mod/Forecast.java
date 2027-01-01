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
    double at(int i){return signal(Scan.dx(i),Scan.dz(i));}
    double detail(int i){return signal(Detail.x(i),Detail.z(i));}
    private double signal(int dx,int dz){
        double sum=0;
        for(var s:sources){double x=dx-s.x,z=dz-s.z,q=(x*x+z*z)/s.variance;
            if(q<12)sum+=s.strength*Math.exp(-.5*q);}
        return Math.tanh(sum/42000);
    }
}
