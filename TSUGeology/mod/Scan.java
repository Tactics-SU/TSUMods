package tsu.geology.mod;

import java.util.*;
import java.util.function.IntToDoubleFunction;

/** One 32x32 plane per method. -128 = unknown, zero = measured background. */
final class Scan {
    static final int CAP=320000,RADIUS=1536;
    static final int[][] sectors=new int[9][];
    static int dx(int i){return (i%32)*128-1984;}
    static int dz(int i){return (i/32)*128-1984;}
    static int dist(int i){return dx(i)*dx(i)+dz(i)*dz(i);}
    static boolean inside(int s,int i){
        int x=dx(i),z=dz(i);
        return dist(i)<=RADIUS*RADIUS&&switch(s){
            case 0->true;case 1->x>0&&z<0;case 2->x>0&&z>0;case 3->x<0&&z>0;case 4->x<0&&z<0;
            case 5->z<0;case 6->x>0;case 7->z>0;default->x<0;};
    }
    static {
        for(int s=0;s<9;s++){
            int k=s;
            sectors[s]=java.util.stream.IntStream.range(0,1024).filter(i->inside(k,i)).boxed()
                .sorted(Comparator.comparingInt(Scan::dist)).mapToInt(i->i).toArray();
        }
    }
    static byte[] blank(){byte[] b=new byte[3072];Arrays.fill(b,Byte.MIN_VALUE);return b;}
    final byte[] map=blank();
    byte[] fine;
    int focus=-1;
    int[] order;
    boolean detailed(){return focus>=0;}
    boolean focus(int cell){
        if(run||!Detail.allowed(cell)||!Archive.known(map,method,cell))return false;
        if(cell==focus)return true;
        if(fine==null)fine=Detail.blank();
        focus=cell;order=Detail.order(cell);cursor=credit=remaining=0;fast=false;
        fine[method*Detail.AREA+Detail.node(cell,12)]=map[method*1024+cell];
        for(int i:order)if(fine[method*Detail.AREA+i]==Byte.MIN_VALUE)remaining++;
        return true;
    }
    byte[] view(){
        if(!detailed())return Arrays.copyOfRange(map,method*1024,method*1024+1024);
        var plane=new byte[1024];Arrays.fill(plane,Byte.MIN_VALUE);
        for(int k=0;k<25;k++)plane[k]=fine[method*Detail.AREA+Detail.node(focus,k)];
        return plane;
    }
    int energy,method,sector,cursor,credit,remaining;
    boolean run,fast;
    long nextPulse;
    Scan(){select(0,0);}
    void select(int m,int s){
        focus=-1;order=sectors[s];method=m;sector=s;cursor=credit=remaining=0;run=fast=false;
        for(int i:sectors[s])if(map[m*1024+i]==Byte.MIN_VALUE)remaining++;
    }
    int duration(){return detailed()?50:sector==0?6000:sector<=4?2400:3600;}
    private int stride(){return detailed()?1:order.length;}
    private int units(){return Math.ceilDiv(remaining*duration()-credit,stride());}
    int ticks(){return Math.ceilDiv(units(),fast?10:1);}
    int demand(){return fast?0:price()*Math.min(units(),fast?10:1);}
    void start(boolean creative){fast=creative;run=remaining>0;}
    int price(){return (method+1)*16;}
    boolean working(){return run&&remaining>0&&(fast||energy>=price());}
    boolean tick(long now,IntToDoubleFunction forecast){
        if(!working())return false;
        int steps=fast?Math.min(units(),10):Math.min(demand()/price(),energy/price());
        if(!fast)energy-=steps*price();credit+=steps*stride();
        byte[] plane=detailed()?fine:map;int offset=method*(detailed()?Detail.AREA:1024);
        boolean pulse=now>=nextPulse;if(pulse)nextPulse=now+40;
        while(credit>=duration()){
            while(plane[offset+order[cursor]]!=Byte.MIN_VALUE)cursor++;
            int cell=order[cursor++];plane[offset+cell]=(byte)Math.round(100*forecast.applyAsDouble(cell));
            credit-=duration();if(--remaining==0){run=false;credit=0;}
        }
        return pulse;
    }
}
