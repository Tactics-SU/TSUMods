package tsu.geology.mod;

import java.util.*;
import net.minecraft.core.BlockPos;
import tsu.geology.Region;
import tsu.geology.mod.api.*;
import static tsu.geology.mod.MapChecks.check;

/** Blind choice from the same observation as SurveyChecks. Deposit enters only in score(). */
final class ZoneTrials {
    record Trial(ExcavationZone coarse,ExcavationZone refined){}
    static Trial predict(int method,int cell,byte value,byte[] local){
        var sheet=Scan.blank();sheet[method*1024+cell]=value;
        var fine=Detail.blank();System.arraycopy(local,0,fine,method*Detail.AREA,Detail.AREA);
        var a=new ZoneEstimate();var b=new ZoneEstimate();var station=new BlockPos(0,66,0);
        a.observe(station,sheet,null);b.observe(station,sheet,fine);
        var overview=a.plan(List.of()).zones().getFirst();
        // The signed lobe chosen by the test strategy; no source or ore label.
        int sign=Integer.signum(value);
        var focus=b.plan(List.of()).zones().stream().filter(zone->{
            int x=zone.min().getX()+8,z=zone.min().getZ()+8;
            int j=Detail.AREA/2+z/32*Detail.SIDE+x/32;
            return local[j]!=Byte.MIN_VALUE&&local[j]*sign>0;
        }).findFirst().orElseThrow();
        return new Trial(overview,focus);
    }
    private static final class Score {
        int trials,hits,center,ore,volume;
        void add(ExcavationZone zone,Region.Deposit owner){
            var a=zone.min();var b=zone.max();int old=ore;boolean[] middle={false};trials++;
            volume+=(b.getX()-a.getX()+1)*(b.getY()-a.getY()+1)*(b.getZ()-a.getZ()+1);
            for(int cx=a.getX()>>4;cx<=b.getX()>>4;cx++)for(int cz=a.getZ()>>4;cz<=b.getZ()>>4;cz++)
                owner.generate(cx,cz,(x,z)->AtlasData.REF,(x,y,z,m)->{
                    if(x<a.getX()||x>b.getX()||z<a.getZ()||z>b.getZ()||y<a.getY()||y>b.getY())return;
                    ore++;if(2*x==a.getX()+b.getX()&&2*z==a.getZ()+b.getZ())middle[0]=true;
                });
            if(ore>old)hits++;if(middle[0])center++;
        }
        public String toString(){return "targets="+trials+" hit="+hits+" center="+center+" ore="+ore+" volume="+volume;}
    }
    private final Score coarse=new Score(),fine=new Score();
    void score(Trial trial,Region.Deposit owner){coarse.add(trial.coarse,owner);fine.add(trial.refined,owner);}
    void report(){
        check(coarse.trials==207&&fine.trials==207&&coarse.volume==207*33*33*24&&fine.volume==207*17*17*24);
        System.out.println("Blind P1 Y34..57, overview "+coarse+"; detail "+fine);
    }
}
