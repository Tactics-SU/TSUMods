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
        var response=new Response(Response.Method.valueOf(a.method.name()),Response.Band.valueOf(a.band.name()),a.width);
        int reach=response.reach;
        for(int i=(p.x()-reach)>>7;i<=(p.x()+reach)>>7;i++)for(int j=(p.z()-reach)>>7;j<=(p.z()+reach)>>7;j++){
            var bin=bins.get(new Point(i,j));if(bin==null)continue;
            for(var s:bin)response.add(s.point.x()-p.x(),s.point.z()-p.z(),s.lo,
                Math.min(ceiling(s.point),s.hi),s.surface,s.area,s.family);
        }
        return new Sample(response.raw(),response.depth());
    }
}
