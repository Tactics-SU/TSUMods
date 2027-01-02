package tsu.geology.mod;
import java.nio.file.*;
import java.io.*;
import java.util.*;

/** Server configuration; timing and power never change the meaning of a reading. */
record FieldTuning(Grid regional,Grid local,List<Instrument> methods,int micros,int pulseTicks){
    record Grid(int radius,int step,int width,int seconds){
        int half(){return radius/step;}
        int side(){return half()*2+1;}
    }
    record Instrument(int fePerTick,double impact,double gain){}
    static FieldTuning load(Path path){
        var props=new Properties();
        if(!Files.notExists(path))try(var in=Files.newBufferedReader(path)){props.load(in);}
        catch(IOException e){throw new UncheckedIOException(e);}
        return parse(props);
    }
    static FieldTuning parse(Properties p){
        var list=new ArrayList<Instrument>();int i=0;
        for(var m:Response.Method.values()){
            String key=m.name().toLowerCase(Locale.ROOT)+".";
            list.add(new Instrument(num(p,key+"fePerTick",new int[]{16,48,32,120}[i],1,16000),
                num(p,key+"impact",new int[]{10,45,20,95}[i],0,100)/100.,num(p,key+"gain",100,1,1000)/100.));i++;
        }
        return new FieldTuning(grid(p,"regional.",1536,256,160,1080),grid(p,"local.",256,16,16,240),
            List.copyOf(list),num(p,"budgetMicros",2000,100,10000),num(p,"pulseTicks",40,1,1200));
    }
    private static Grid grid(Properties p,String key,int r,int s,int w,int seconds){
        var g=new Grid(num(p,key+"radius",r,8,3072),num(p,key+"step",s,8,512),
                num(p,key+"width",w,8,192),num(p,key+"seconds",seconds,1,86400));
        if(g.half()<1||g.half()>32||g.radius%g.step!=0)throw new IllegalArgumentException(key+"radius must be 1..32 whole steps");
        return g;
    }
    private static int num(Properties p,String k,int fallback,int min,int max){
        int n=Integer.parseInt(p.getProperty(k,Integer.toString(fallback)).trim());
        if(n<min||n>max)throw new IllegalArgumentException(k+" outside "+min+".."+max);return n;
    }
}
