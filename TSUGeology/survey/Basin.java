package tsu.geology.mod;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import static tsu.geology.mod.DeepModel.*;

/** A bounded experiment. Coordinates are absolute block coordinates throughout. */
final class Basin {
    record Point(int x,int z) {
        double distance(Point p){return Math.hypot(x-p.x,z-p.z);}
        Point move(int dx,int dz){return new Point(x+dx,z+dz);}
    }
    record Column(int top,Map<Integer,String> ores) {}
    final Point home;
    final DeepModel model;
    final Map<Point,Column> actual=new HashMap<>();
    final Map<Point,Lens> chunks=new HashMap<>();
    final Map<Point,Integer> anchors=new HashMap<>();
    final List<Lens> bodies=new ArrayList<>();
    final byte[][] observations=new byte[2][];
    final boolean imported;
    static final int LIMIT=1792;
    boolean inside(Point p){return Math.abs((long)p.x-home.x)<=LIMIT && Math.abs((long)p.z-home.z)<=LIMIT;}
    static String text(ZipFile zip,String key)throws IOException{return new String(bytes(zip,key),java.nio.charset.StandardCharsets.UTF_8);}
    static byte[] bytes(ZipFile zip,String key)throws IOException{
        var entry=zip.getEntry(key);if(entry==null||entry.getSize()<0||entry.getSize()>4000000)throw new IOException(key);
        try(var in=zip.getInputStream(entry)){return in.readAllBytes();}
    }
    Basin(Path file,long seed,boolean edge)throws IOException{
        imported=file!=null;
        Mask mask;
        if(imported)try(var zip=new ZipFile(file.toFile())){
            var a=text(zip,"meta").strip().split(" ");seed=Long.parseLong(a[0]);home=new Point(Integer.parseInt(a[1]),Integer.parseInt(a[2]));
            mask=Mask.parse(text(zip,"mask").lines().toList());
            for(String l:text(zip,"heights").lines().toList()){
                int[] v=Arrays.stream(l.split(" ")).mapToInt(Integer::parseInt).toArray();anchors.put(new Point(v[0],v[1]),v[2]);
            }
            observations[0]=bytes(zip,"sheet");observations[1]=bytes(zip,"detail");
            if(observations[0].length!=3072||observations[1].length!=28227)throw new IOException("Grid dimensions");
            String[] ids=text(zip,"ids").split(" ");var in=new DataInputStream(new ByteArrayInputStream(bytes(zip,"actual")));
            while(in.available()>0){
                var p=new Point(in.readInt(),in.readInt());int top=in.readShort();var ores=new HashMap<Integer,String>();
                for(int n=in.readUnsignedShort();n>0;n--)ores.put((int)in.readShort(),ids[in.readUnsignedByte()-1]);
                actual.put(p,new Column(top,Map.copyOf(ores)));
            }
        }else{
            home=new Point(0,0);var set=new HashSet<Mask.Cell>();
            if(edge)for(int x=-48;x<=48;x++)for(int z=-48;z<=48;z++)if(x*x+z*z<=48*48)set.add(new Mask.Cell("minecraft:overworld",x,z));
            mask=new Mask(set);
        }
        model=new DeepModel(seed,-64,"minecraft:overworld",mask,Craftoria.families,(x,z)->imported?Objects.requireNonNull(anchors.get(new Point(x,z)),"Missing reference height"):terrain(x,z));
        int pad=LIMIT+768;
        for(var s:model.query(home.x-pad,home.z-pad,home.x+pad+1,home.z+pad+1)){
            Lens l=model.lens(s);bodies.add(l);
            int w=s.family().width()/2,h=s.family().length()/2;
            for(int x=(s.x()-w)>>4;x<=(s.x()+w-1)>>4;x++)for(int z=(s.z()-h)>>4;z<=(s.z()+h-1)>>4;z++){
                var k=new Point(x,z);if(model.allowed(x,z))chunks.putIfAbsent(k,l);
            }
        }
    }
    int terrain(int x,int z){return 70+(int)Math.round(18*Math.sin(x*.006+model.seed%101)+12*Math.cos(z*.009)+5*Math.sin(.023*(x+z)));}
    boolean allowed(Point p){return model.allowed(p.x>>4,p.z>>4);}
    Lens at(Point p){
        Lens l=chunks.get(new Point(p.x>>4,p.z>>4));if(l==null)return null;
        if(covers(l,p))return l;
        for(var other:bodies)if(covers(other,p))return other;
        return null;
    }
    static boolean covers(Lens l,Point p){var s=l.site;int w=s.family().width()/2,h=s.family().length()/2;
        return p.x>=s.x()-w&&p.x<s.x()+w&&p.z>=s.z()-h&&p.z<s.z()+h;}
    int surface(Point p){var a=actual.get(p);if(a!=null)return a.top;
        if(!imported)return terrain(p.x,p.z);
        var l=at(p);return l==null?64:l.anchor; // reference plane, not an observed ground level
    }
}
