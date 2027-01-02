package tsu.geology.mod;
import java.util.*;
import static tsu.geology.mod.Physics.*;
import static tsu.geology.mod.Basin.Point;

final class Sheet {
    final Setup setup;final Point origin;
    final Map<Point,Sample> samples=new LinkedHashMap<>();
    final String name;final int offset;
    Sheet(Setup setup,Point origin,String name,int offset){this.setup=setup;this.origin=origin;this.name=name;this.offset=offset;}
    int number;
    public String toString(){return number+". "+name;}
    static Sheet legacy(Basin b,int m,int plane){
        int step=plane==0?128:32,n=plane==0?32:97,shift=plane==0?1984:1536;
        var method=Method.values()[m];var sheet=new Sheet(new Setup(method,1536,step,0,Band.ALL,1,Scale.LINEAR),b.home,"Архив · "+method+" / "+step,shift%step);
        for(int i=0;i<n*n;i++){int v=b.observations[plane][m*n*n+i];if(v!=-128)sheet.samples.put(b.home.move(i%n*step-shift,i/n*step-shift),new Sample(v*.01,Double.NaN));}
        return sheet;
    }
    double value(Point p,boolean smooth,boolean depth,Sheet prior){
        int s=setup.step();int dx=p.x()-origin.x()-offset,dz=p.z()-origin.z()-offset;
        if(!smooth)return node(origin.move(offset+s*Math.floorDiv(dx+s/2,s),offset+s*Math.floorDiv(dz+s/2,s)),depth,prior);
        double x=Math.floorMod(dx,s)/(double)s,z=Math.floorMod(dz,s)/(double)s,v=0;
        Point a=p.move(-Math.floorMod(dx,s),-Math.floorMod(dz,s));
        for(int i=0;i<2;i++)for(int j=0;j<2;j++){
            double w=(i==0?1-x:x)*(j==0?1-z:z);if(w!=0)v+=w*node(a.move(i*s,j*s),depth,prior);
        }
        return v;
    }
    private double node(Point p,boolean depth,Sheet prior){
        Sample a=samples.get(p);if(a==null)return Double.NaN;
        double value=depth?a.depth():setup.display(a.raw());
        return prior==null?value:value-prior.node(p,depth,null);
    }
}
