package tsu.geology.sim;

import tsu.geology.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Compiles against either the game jar alone or the standalone jar alone. */
public final class Control {
    static final String[] IDS={"*","Fe","Cu","Coal","Ni","Co"};
    static final String[] MODES={"standard","rail"};
    static final int[][] ORIGINS={{0,0},{768,-144},{-96,32}};
    static final int[][] EXPECT={{996,851,721,711,396},{998,877,771,733,458},{997,847,728,729,410},
                                 {863,601,455,460,113},{906,645,528,481,150},{870,615,461,468,120}};
    static final int[][] QUANT={{868,992,967,1675,1050,1905,1053,2007},{952,1616,1199,2144,1613,2624,1630,2842}};
    static Reader read(String file){return new InputStreamReader(Objects.requireNonNull(Control.class.getResourceAsStream("/profiles/"+file+".properties")),StandardCharsets.UTF_8);}
    static final int MISS=Integer.MAX_VALUE;
    static class Distances {
        final int[][] first=new int[IDS.length][1000],second=new int[IDS.length][1000];
        final int[] near=new int[5];
        int bodies;
        void add(int n,WorldPlan world,int r){
            int x=world.sx,z=world.sz;
            for(int i=0;i<IDS.length;i++)first[i][n]=second[i][n]=MISS;
            for(var d:world.query(x-r,z-r,x+r+1,z+r+1)){
                if(d.family().kind()!=RegionConfig.Kind.industrial)continue;
                int dx=d.x()-x,dz=d.z()-z,k=dx*dx+dz*dz;
                if(k>r*r)continue;
                bodies++;
                for(int i=0;i<IDS.length;i++)if(i==0||d.family().ores().ids().contains(IDS[i])){
                    if(k<first[i][n]){second[i][n]=first[i][n];first[i][n]=k;}
                    else if(k<second[i][n])second[i][n]=k;
                }
            }
            boolean all=true;
            for(int i=0;i<4;i++)if(first[i][n]<=1536*1536)near[i]++;else all=false;
            if(all)near[4]++;
        }
        static int q(int[] data,int rank){int k=data[rank-1];return k==MISS?-1:(int)Math.round(Math.sqrt(k));}
        void report(int mode,boolean control){
            int[] quant=new int[8];
            for(int i=0;i<IDS.length;i++){
                if(control&&i>=4)break;
                var a=first[i];var b=second[i];Arrays.sort(a);Arrays.sort(b);
                if(i<4){quant[2*i]=q(a,500);quant[2*i+1]=q(a,900);}
                System.out.printf("%s first=%d/%d second=%d/%d R1536=%d/%d R3072=%d/%d missing=%d/%d%n",IDS[i],q(a,500),q(a,900),q(b,500),q(b,900),count(a,1536),count(b,1536),count(a,3072),count(b,3072),1000-count(a,8192),1000-count(b,8192));
                if(control&&(count(a,8192)!=1000||count(a,3072)!=new int[][]{{1000,999,994,991},{1000,988,946,931}}[mode][i]))throw new AssertionError(IDS[i]);
            }
            if(control&&(!Arrays.equals(quant,QUANT[mode])||count(second[0],1536)!=(mode==0?987:750)))throw new AssertionError(Arrays.toString(quant));
            System.out.println("R8192 industrial="+bodies);
        }
        static long count(int[] data,int r){return Arrays.stream(data).filter(k->k<=r*r).count();}
    }
    public static void main(String[] args)throws Exception{
        boolean control=args.length==0;
        RegionConfig cfg;Properties p=new Properties();
        try(var r=read(control?"playable/region":args[0].equals("deep")?"industrial/resized":"industrial/region");var t=read("playable/transport")){cfg=RegionConfig.load(r);p.load(t);}
        for(int m=0;m<2;m++)for(int o=0;o<3;o++){
            var preset=WorldPlan.Preset.read(p,MODES[m],MODES[m]);var origin=ORIGINS[o];
            var local=new Distances();var full=new Distances();
            for(int n=0;n<1000;n++){
                var world=new WorldPlan(cfg,42+n,preset,origin[0],origin[1],(x,z)->true);
                local.add(n,world,2304);
                if(o==0)full.add(n,world,8192);
            }
            System.out.println(MODES[m]+Arrays.toString(origin)+Arrays.toString(local.near));
            if(control&&!Arrays.equals(local.near,EXPECT[3*m+o]))throw new AssertionError();
            if(o==0){if(!Arrays.equals(local.near,full.near))throw new AssertionError();full.report(m,control);}
        }
    }
}
