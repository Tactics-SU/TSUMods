package tsu.geology.mod;
import java.util.*;
import static tsu.geology.mod.Basin.Point;

/** Experimental transfer functions, not calibrated SI units. */
final class Physics {
    enum Method { MAG,EM,GR,SEIS }
    enum Band { ALL,UPPER,LOWER }
    enum Scale { TANH,LOG,LINEAR }
    record Setup(Method method,int radius,int step,int width,Band band,double gain,Scale scale){
        double display(double v){double a=v*gain;return 100*switch(scale){
            case TANH->Math.tanh(a);case LOG->Math.copySign(Math.min(1,Math.log1p(Math.abs(a))/Math.log(11)),a);
            case LINEAR->Math.clamp(a,-1,1);};}
    }
    record Sample(double raw,double depth){}
    record Source(Point point,int lo,int hi,int surface,DeepModel.Family family,double area){}
    final Basin world;
    final Map<Point,List<Source>> bins=new HashMap<>();
    final List<Cut> cuts=new ArrayList<>();
    record Cut(Point center,int radius,int floor){boolean includes(Point p){return p.distance(center)<=radius;}}
    Physics(Basin b){
        world=b;
        for(var l:b.bodies){var s=l.site;var f=s.family();int left=s.x()-f.width()/2,top=s.z()-f.length()/2;
            for(int i=left;i<left+f.width();i+=8)for(int j=top;j<top+f.length();j+=8){
                var p=new Point(i+4,j+4);if(!b.allowed(p))continue;
                var body=l.body(p.x(),p.z());if(body.top()<body.bottom())continue;
                bins.computeIfAbsent(new Point(p.x()>>7,p.z()>>7),k->new ArrayList<>()).add(new Source(p,body.bottom(),body.top(),l.anchor,f,64*f.fill()*.01));
            }
        }
    }
    int ceiling(Point p){int y=319;for(var c:cuts)if(c.includes(p))y=Math.min(y,c.floor-1);return y;}
    Sample measure(Point p,Setup a){
        if(!world.inside(p)||!world.allowed(p))return null;
        double sum=0,moment=0,weight=0;boolean seis=a.method==Method.SEIS;
        int reach=seis?3*a.width:(int)Math.ceil(3*Math.hypot(a.width*1.35,100));
        for(int i=(p.x()-reach)>>7;i<=(p.x()+reach)>>7;i++)for(int j=(p.z()-reach)>>7;j<=(p.z()+reach)>>7;j++){
            var bin=bins.get(new Point(i,j));if(bin==null)continue;
            for(var s:bin){double x=s.point.x()-p.x(),z=s.point.z()-p.z(),r=x*x+z*z;
                if(r>reach*reach)continue;
                int lo=a.band==Band.UPPER?Math.max(0,s.lo):s.lo;
                int hi=Math.min(ceiling(s.point),a.band==Band.LOWER?Math.min(-1,s.hi):s.hi);if(hi<lo)continue;
                double d=Math.max(0,s.surface-(lo+hi)*.5),w=a.width;
                double variance=switch(a.method){case MAG->w*w+.32*d*d;case EM->.64*w*w+.16*d*d;case GR->1.7*w*w+.56*d*d;case SEIS->w*w;};
                double q=r/variance;if(q>9)continue;
                double k=Math.exp(-q*.5)/(2*Math.PI*variance);
                if(seis){double v=k*64;weight+=v;moment+=v*Math.max(0,s.surface-hi);sum+=v*2;}
                else{
                    double decay=switch(a.method){case MAG->(1-q*.22)/Math.pow(1+d/80,2);case EM->Math.exp(-d/60);default->1/(1+d/120);};
                    sum+=s.area*(hi-lo+1)*s.family.contrast(a.method.ordinal())*decay*k/5;
                }
            }
        }
        return new Sample(sum,weight>.12?moment/weight:Double.NaN);
    }
}
