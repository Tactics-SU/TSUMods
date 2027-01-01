package tsu.geology.sim;

import java.util.*;
import static java.lang.Math.*;
import tsu.geology.sim.Sounding.Cell;
import tsu.geology.sim.Drilling.Site;

final class Traverse {
    // Same forward model as the station, sampled locally on a denser grid.
    static List<Cell> survey(Sounding s,Cell c){
        var out=new ArrayList<Cell>();
        for(int x=c.x()-64;x<=c.x()+64;x+=32)for(int z=c.z()-64;z<=c.z()+64;z+=32){
            int[] values=new int[3];
            for(int m=0;m<3;m++){
                double sum=0;for(var source:s.sources)sum+=source.contribution(x,z,m);
                values[m]=(int)round(100*tanh(sum/42000));
            }
            out.add(new Cell(x,z,values));
        }
        return List.copyOf(out);
    }
    // No world, owners or predicted depths. Estimate a peak, then bracket along the stronger gradient.
    static List<Site> rank(List<Cell> sheet,Cell goal,int m,boolean fine){
        int sign=Integer.signum(goal.values()[m]);double sum=0,sx=0,sz=0;
        int peak=-1,nearest=Integer.MAX_VALUE,px=0,pz=0;
        for(var c:sheet){
            int x=c.x()-goal.x(),z=c.z()-goal.z();if(abs(x)>128||abs(z)>128)continue;
            int v=max(0,sign*c.values()[m]);int d=x*x+z*z;
            sum+=v;sx+=v*x;sz+=v*z;
            if(v>peak||v==peak&&d<nearest){peak=v;nearest=d;px=x;pz=z;}
        }
        if(sum>0){sx/=sum;sz/=sum;}
        int x=goal.x()+(fine?px:clamp(round(sx),-64,64));
        int z=goal.z()+(fine?pz:clamp(round(sz),-64,64));
        int dx=abs(sx)>=abs(sz)?(sx<0?-40:40):0,dz=dx==0?(sz<0?-40:40):0;
        return List.of(new Site(x,z),new Site(x+dx,z+dz),new Site(x-dx,z-dz));
    }
}
