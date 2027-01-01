package tsu.geology.mod;

import java.util.*;
import java.util.stream.IntStream;

/** One shared 32 m lattice per controller. Adjacent traverses share their border. */
final class Detail {
    static final int STEP=32, SIDE=2*Scan.RADIUS/STEP+1, AREA=SIDE*SIDE;
    static int x(int i){return (i%SIDE)*STEP-Scan.RADIUS;}
    static int z(int i){return (i/SIDE)*STEP-Scan.RADIUS;}
    static int targetX(int target){return target<1024?Scan.dx(target):x(target-1024);}
    static int targetZ(int target){return target<1024?Scan.dz(target):z(target-1024);}
    static int node(int cell,int k){
        int x=Scan.dx(cell)/STEP+k%5-2,z=Scan.dz(cell)/STEP+k/5-2;
        return AREA/2+z*SIDE+x;
    }
    static boolean allowed(int cell){return cell>=0&&cell<1024&&Scan.inside(0,cell);}
    static boolean inside(int i){return i>=0&&i<AREA&&x(i)*x(i)+z(i)*z(i)<=Scan.RADIUS*Scan.RADIUS;}
    static int[] order(int cell){
        if(!allowed(cell))throw new IllegalArgumentException("outside GS-1");
        return IntStream.range(0,25).map(k->node(cell,k)).filter(Detail::inside).boxed()
            .sorted(Comparator.comparingInt(i->{int a=x(i)-Scan.dx(cell),b=z(i)-Scan.dz(cell);return a*a+b*b;}))
            .mapToInt(i->i).toArray();
    }
    static byte[] blank(){var a=new byte[3*AREA];Arrays.fill(a,Byte.MIN_VALUE);return a;}
    static boolean valid(byte[] a){
        if(a.length!=3*AREA)return false;
        for(int i=0;i<a.length;i++)if(a[i]!=Byte.MIN_VALUE&&(a[i]<-100||a[i]>100||!inside(i%AREA)))return false;
        return true;
    }
    static boolean known(byte[] a,int mode,int i){
        if(i<0||i>=AREA)return false;
        return mode==3?a[i]!=-128||a[i+AREA]!=-128||a[i+2*AREA]!=-128:a[i+mode*AREA]!=-128;
    }
}
