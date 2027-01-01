package tsu.geology.sim;

import consumer.PulseListener;
import java.io.*;
import static tsu.geology.sim.ExplorationChecks.check;

public class ScanChecks {
    static void sweep(Prospecting w,int level,int method,int sector) throws Exception {
        Station s=new Station(w);s.select(level,method,sector);s.energy=s.capacity();s.radio=false;
        int seconds=sector==0?300:sector<=4?120:180;
        var a=s.sheet();var reader=new PulseListener(s);s.start();
        check(Math.abs(s.remaining()-seconds)<1e-6,"duration");
        for(int i=1;i<seconds*20;i++)s.tick(.05);
        check(s.scanning&&s.remaining()>.049,"not early");s.tick(.05);
        check(!s.scanning&&s.queue.isEmpty(),"deadline "+level+"/"+sector);
        s.start();s.tick(8);check(reader.received.size()==seconds/2,"pulse count");
        for(int i=0;i<reader.received.size();i++){
            var p=reader.received.get(i);
            check(Math.abs(p.seconds()-i*2)<1e-6&&p.x()==0&&p.z()==0&&p.y()==w.surface(0,0)&&p.intensity()==(level+1)/3.0,"pulse");
        }
        for(int i=0;i<a.data.length;i++){
            int x=a.x(i),z=a.z(i);
            boolean match=switch(sector){case 1->x>0&&z<0;case 2->x>0&&z>0;case 3->x<0&&z>0;case 4->x<0&&z<0;
                case 5->z<0;case 6->x>0;case 7->z>0;case 8->x<0;default->true;};
            check(!Float.isNaN(a.data[i])==(match&&Math.hypot(x,z)<=a.radius)&&Float.isNaN(a.received[i]),"coverage");
        }
        check(s.capacity()-s.energy==s.total*s.price(),"consumption");
        if(level==0&&sector==5){
            var buf=new ByteArrayOutputStream();s.save(buf);
            var copy=Station.load(new ByteArrayInputStream(buf.toByteArray()),null);
            check(copy.sector==5&&java.util.Arrays.equals(copy.sheet().data,a.data),"half sheet");
            s.select(0,method,0);s.start();check(s.remaining()==150,"credit existing coverage");
        }
        reader.close();
    }
    public static void main(String[] args)throws Exception{
        var w=new Prospecting(99,null);
        for(int l=0;l<3;l++)for(int m=0;m<3;m++)for(int k=0;k<9;k++)sweep(w,l,m,k);
        var s=new Station(w);var reader=new PulseListener(s);
        s.start();s.tick(.125);s.scanning=false;s.tick(30);s.start();s.power=false;s.tick(30);
        check(reader.received.size()==1&&s.remaining()==299.875,"pause");
        s.power=true;s.energy=0;s.tick(100);check(reader.received.size()==1,"empty");
        s.energy=10;s.tick(50);check(reader.received.size()==2&&s.energy==0&&s.total-s.queue.size()==1,"partial tick");
        s.energy=s.capacity();s.speedup=60;s.tick(1);check(reader.received.size()==32,"acceleration");
        reader.close();s.tick(10);check(reader.received.size()==32&&!s.scanning,"unsubscribe");
        if(args.length!=0)try(var in=new BufferedInputStream(new FileInputStream(args[0]))){
            var old=Station.load(in,null);old.start();check(old.sector==2&&old.total==203-35,"legacy sheet");
            System.out.println("0.9.0 sheet PASS");
        }
        System.out.println("81 scans and ground pulses PASS");
    }
}
