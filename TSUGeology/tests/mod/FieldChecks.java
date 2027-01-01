package tsu.geology.mod;

import io.netty.buffer.Unpooled;
import java.util.*;

public class FieldChecks {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args)throws Exception {
        var old=new net.minecraft.nbt.CompoundTag();old.putInt("gpMethod",2);old.putInt("gpThreshold",7);old.putInt("gpFE",815);old.putBoolean("gpInventory",true);
        check(Signal.mode(old)==2);old.putBoolean("gpDetect",true);check(Signal.mode(old)==Signal.ANY);
        for(int dir:new int[]{1,-1})for(int i=1;i<=4;i++){
            Signal.cycle(old,dir);check(Signal.mode(old)==Math.floorMod(3+dir*i,4)&&!old.contains("gpDetect"));
        }
        check(old.getInt("gpThreshold")==7&&old.getInt("gpFE")==815&&old.getBoolean("gpInventory"));
        var props=new Properties();
        try(var in=FieldChecks.class.getResourceAsStream("/profiles/playable/exploration.properties")){props.load(in);}
        if(args.length>0){
            var in=new Scanner(System.in);int sites=0;
            while(in.hasNextInt()){
                int n=in.nextInt(),x=in.nextInt(),y=in.nextInt(),z=in.nextInt();
                Moment[] readings={new Moment(),new Moment(),new Moment()};var all=new Moment.Reading(Signal.ANY);
                for(int i=0;i<n;i++){
                    int dx=in.nextInt(),dy=in.nextInt(),dz=in.nextInt();
                    var profile=props.getProperty(in.next()).split(",");
                    all.add(dx,dy,dz,Arrays.stream(profile).mapToDouble(Double::parseDouble).toArray());
                    for(int j=0;j<3;j++)readings[j].add(dx,dy,dz,Double.parseDouble(profile[j]));
                }
                int[] actual=new int[3];
                for(int j=0;j<3;j++){
                    actual[j]=readings[j].result(j,true).value();check(actual[j]==in.nextInt());
                }
                var hit=all.result(true);int winner=0;
                for(int j=1;j<3;j++)if(Math.abs(actual[j])>Math.abs(actual[winner]))winner=j;
                check(hit.method()==winner&&hit.value()==actual[winner]&&hit.sector()==readings[winner].result(winner,true).sector());
                System.out.printf("Snapshot (%d,%d,%d): MAG EM GR %s%n",x,y,z,Arrays.toString(actual));sites++;
            }
            check(sites==3);
        }
        var buf=Unpooled.buffer();
        for(int i=0;i<6;i++){
            var c=new Signal.Control(i);Signal.Control.CODEC.encode(buf,c);check(Signal.Control.CODEC.decode(buf).equals(c));
        }
        for(int threshold=10;threshold<=100;threshold+=10)for(int v=-100;v<=100;v++){
            var a=new Signal(3,v,0,true,2);check(a.soundDelay(threshold)==(Math.abs(v)>=threshold?20:0));
            check(new Signal(3,v,-1,false,3).soundDelay(threshold)==0);
            Signal.CODEC.encode(buf,a);check(Signal.CODEC.decode(buf).equals(a)&&!buf.isReadable());
        }
        var em=new Moment.Reading(Signal.ANY);em.add(-4,1,0,new double[]{0,800,-500});
        check(em.result(true).method()==1&&em.result(true).value()>0&&em.result(true).sector()==2);
        var any=new Moment.Reading(Signal.ANY);check(any.result(true).method()==3);
        any.add(0,0,0,new double[]{160,-160,0});check(any.result(true).method()==0);
        any.add(0,0,1,new double[]{0,0,-640});check(any.result(true).method()==2&&any.result(true).value()<0&&any.result(true).sector()==0);
        check(!any.result(false).complete()&&any.result(false).value()==0&&any.result(false).method()==3);
        System.out.println("ANY PASS: legacy detect, bidirectional cycle, signed winner, ties, incomplete, 2010 thresholds and codec");
        int runs=0;
        for(String ore:List.of("Fe","Cu","Coal"))for(int mode=0;mode<3;mode++){
            double contrast=Double.parseDouble(props.getProperty(ore).split(",")[mode]);
            // Fixed eastward lens; remove the far half, then the rest. Reference uses direct distance.
            int previous=101;
            for(int width:new int[]{16,4,0}){
                var m=new Moment();var single=new Moment.Reading(mode);double expected=0;
                double[] contrasts=Arrays.stream(props.getProperty(ore).split(",")).mapToDouble(Double::parseDouble).toArray();
                for(int x=1;x<=width;x++)for(int z=-6;z<=6;z++)for(int y=-14;y<=-3;y++){
                    expected+=contrast*Math.pow(1-Math.hypot(Math.hypot(x,z),y)/32,2);
                    m.add(x,y,z,contrast);single.add(x,y,z,contrasts);
                }
                m.add(32,0,0,100);m.add(33,0,0,100);
                var s=m.result(mode,true);check(single.result(true).equals(s)&&single.result(false).equals(m.result(mode,false)));
                check(s.soundDelay(10)==s.soundDelay(100)&&(s.soundDelay(100)>0)==(Math.abs(s.value())>=3));
                check(Math.abs(m.sum-expected)<1e-8&&s.value()==Math.round(100*expected/(Math.abs(expected)+160)));
                check(Math.abs(s.value())<=previous);previous=Math.abs(s.value());
                if(width==0)check(s.value()==0&&s.direction(0).isEmpty());
                if(s.value()!=0)check(s.direction(0).equals("<")&&s.direction(-90).equals("^")&&s.direction(180).equals(">"));
                var incomplete=m.result(mode,false);check(!incomplete.complete()&&incomplete.sector()==-1);
                Signal.CODEC.encode(buf,s);check(buf.readableBytes()==5&&Signal.CODEC.decode(buf).equals(s));runs++;
            }
        }
        buf.release();
        int count=0;
        for(int a:new int[]{-33,-16,-1,0,1,7,15,32}){
            int hits=0;
            for(int i=0;i<125;i++){
                int x=(i%5-2)*16-(a&15),y=(i/25-2)*16-(-a&15),z=(i/5%5-2)*16-((a+3)&15);
                if(!Moment.intersects(x,y,z))continue;
                for(int u=x;u<x+16;u++)for(int v=y;v<y+16;v++)for(int w=z;w<z+16;w++)if(u*u+v*v+w*w<1024)hits++;
            }
            if(count==0)for(int x=-32;x<=32;x++)for(int y=-32;y<=32;y++)for(int z=-32;z<=32;z++)if(Math.hypot(Math.hypot(x,y),z)<32)count++;
            check(hits==count);
        }
        System.out.println("Field checks PASS: "+runs+" readings, 8 section offsets, sphere="+count);
    }
}
