package tsu.geology.mod;

import java.util.*;
import tsu.geology.*;
import static tsu.geology.mod.MapChecks.check;

final class SurveyChecks {
    // Strategy sees signed, rounded observations only. Positive MAG/EM or negative GR.
    static int strongest(int[] order,byte[] readings,int sign){
        int best=-1,value=0;
        for(int i:order)if(readings[i]!=-128&&sign*readings[i]>value){best=i;value=sign*readings[i];}
        return best;
    }
    static boolean hit(Region.Deposit d,int x,int z){
        boolean[] found={false};
        d.generate(x>>4,z>>4,(a,b)->AtlasData.REF,(a,y,b,m)->{if(a==x&&b==z)found[0]=true;});
        return found[0];
    }
    static void cost(){
        int c=16*32+16;
        for(int m=0;m<3;m++)for(boolean fast:new boolean[]{false,true}){
            var a=new Scan();a.select(m,0);a.energy=Scan.CAP;
            check(!a.focus(c)&&!a.focus(-1)&&!a.focus(1024));
            a.map[m*1024+c]=8;a.map[m*1024+c+1]=12;
            check(a.focus(c)&&a.remaining==24&&a.ticks()==1200);
            a.start(fast);int time=0;
            int expected=fast?120:1200;
            while(a.run){
                check(a.ticks()==expected-time);
                if(time==13){
                    a.run=false;int before=a.energy;check(!a.tick(19,i->1)&&a.energy==before);
                    var tag=new net.minecraft.nbt.CompoundTag();GS.write(tag,a);check(GS.supported(tag));
                    var copy=new Scan();GS.read(tag,copy);
                    check(!copy.run&&copy.credit==a.credit&&copy.focus==c&&Arrays.equals(a.fine,copy.fine));
                    tag.putByteArray("detail32",new byte[2]);check(!GS.supported(tag));
                    a=copy;a.start(fast);
                }
                a.tick(time++,i->-.24);
                if(time==(fast?5:50))check(a.remaining==23);
            }
            check(time==expected&&a.energy==Scan.CAP-(fast?0:1200*16*(m+1))&&a.view()[12]==8&&a.view()[0]==-24);
            a.select(m,0);check(a.focus(c)&&a.remaining==0&&a.ticks()==0);
            check(a.focus(c+1)&&a.remaining==19);a.start(false);a.energy=a.price()+1;
            a.tick(2000,i->0);check(a.credit==1&&a.energy==1&&!a.working());
        }
        System.out.println("Detail PASS: 6 resumes, 24 new nodes in 60/6 s, shared edge, partial FE, invalid NBT");
    }
    static void run(RegionConfig cfg,Properties rules)throws Exception{
        cost();
        var props=new Properties();try(var in=SurveyChecks.class.getResourceAsStream("/profiles/playable/exploration.properties")){props.load(in);}
        var zones=new ZoneTrials();
        int total=0,coarse=0,fine=0,nodes=0,checked=0,extraFE=0;
        int[] search=Arrays.stream(Scan.sectors[0]).filter(i->Scan.dist(i)>896*896).toArray();
        for(String preset:List.of("standard","rail"))for(int seed=42;seed<82;seed++){
            var plan=new WorldPlan(cfg,seed,WorldPlan.Preset.read(rules,preset,preset),0,0,(x,z)->true);
            for(int m=0;m<3;m++){
                var f=new Forecast(plan,0,0,props,m);int sign=m==2?-1:1;
                var sheet=Scan.blank();
                for(int i:Scan.sectors[0]){
                    sheet[i]=(byte)Math.round(100*f.at(i));
                    check(f.at(i)==f.detail(Detail.node(i,12)));checked++;
                }
                int cell=strongest(search,sheet,sign);if(cell<0)continue;
                int[] order=Detail.order(cell);byte[] local=Detail.blank();
                for(int i:order)local[i]=(byte)Math.round(100*f.detail(i));
                int peak=strongest(order,local,sign);check(peak>=0);
                var trial=ZoneTrials.predict(m,cell,sheet[cell],local);
                // Retrospective scoring: dominant same-sign source, then actual generator on reference terrain.
                double max=0;int owner=-1;
                for(int i=0;i<f.sources.size();i++){
                    var s=f.sources.get(i);double x=Scan.dx(cell)-s.x(),z=Scan.dz(cell)-s.z(),q=(x*x+z*z)/s.variance();
                    double v=q<12?sign*s.strength()*Math.exp(-q/2):0;
                    if(v>max){max=v;owner=i;}
                }
                int r=Scan.RADIUS+768;var d=plan.query(-r,-r,r+1,r+1).get(owner);
                check(d.x()==f.sources.get(owner).x()&&d.z()==f.sources.get(owner).z());
                if(Starter.is(d))continue;
                zones.score(trial,d);
                total++;nodes+=order.length-1;extraFE+=(order.length-1)*50*(m+1)*16;
                if(hit(d,Scan.dx(cell),Scan.dz(cell)))coarse++;
                if(hit(d,Detail.x(peak),Detail.z(peak)))fine++;
            }
        }
        zones.report();
        System.out.printf("Playable: 240 attempts, industrial=%d center=%d refined=%d extra nodes=%d centers checked=%d%n",total,coarse,fine,nodes,checked);
        System.out.printf("Extra work %d ticks, %d FE (one method per attempt)%n",nodes*50,extraFE);
        check(total==207&&coarse==63&&fine==168&&nodes==4661&&checked==107520);
    }
}
