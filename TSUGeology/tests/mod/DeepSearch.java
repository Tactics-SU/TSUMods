package tsu.geology.mod;

import java.util.*;

/** Blind decision takes rounded readings only. Flat reference height, not a loaded game. */
public final class DeepSearch {
    record Pick(int coarseX,int coarseZ,int coarse,int x,int z,int fine) {}
    static Pick pick(Forecast device){
        int best=-1,signal=0;
        for(int i=0;i<1024;i++)if(Detail.allowed(i)){
            int reading=(int)Math.round(100*device.at(i));
            if(reading>signal){signal=reading;best=i;}
        }
        if(best<0)return null;
        int x=Scan.dx(best),z=Scan.dz(best),fine=signal;
        for(int i:Detail.order(best)){
            int reading=(int)Math.round(100*device.detail(i));
            if(reading>fine){fine=reading;x=Detail.x(i);z=Detail.z(i);}
        }
        return new Pick(Scan.dx(best),Scan.dz(best),signal,x,z,fine);
    }
    static int drill(DeepModel model,int x,int z){
        int ore=0;
        for(var site:model.query(x,z,x+1,z+1)){
            var lens=model.lens(site);var b=lens.body(x,z);
            for(int y=b.bottom();y<=Math.min(64,b.top());y++)if(lens.ore(x,y,z)!=null)ore++;
        }
        return ore;
    }
    public static void main(String[] args){
        int targets=0,coarse=0,detail=0;int[] saturated=new int[3];int readings=0;
        for(int seed=42;seed<82;seed++){
            var world=new DeepModel(seed,-64,"minecraft:overworld",new DeepModel.Mask(Set.of()),Craftoria.families,(x,z)->64);
            var device=new Forecast(world,0,0,0,true);while(!device.ready()){}
            var p=pick(device);if(seed==42)System.out.println("First locked MAG decision "+p);
            if(p==null)continue;
            targets++;
            if(drill(world,p.coarseX,p.coarseZ)>0)coarse++;
            if(drill(world,p.x,p.z)>0)detail++;
            for(int i=0;i<1024;i++)if(Detail.allowed(i)){
                readings++;double v=Math.abs(device.at(i));double raw=.5*Math.log((1+v)/(1-v));
                for(int j=0;j<3;j++)if(Math.tanh(raw*3/new int[]{1,3,6}[j])>=.995)saturated[j]++;
            }
        }
        System.out.printf("MAG: targets=%d coarse=%d fine=%d saturated=%s/%d%n",targets,coarse,detail,Arrays.toString(saturated),readings);
    }
}
