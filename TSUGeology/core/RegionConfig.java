package tsu.geology;

import java.io.*;
import java.util.*;

public record RegionConfig(long seed, int provinceStep, int districtStep,
                           Weights provinces, Map<String,Province> types,
                           Map<String,District> districts, Map<String,Family> families) {
    public record Province(String name, int rgb, Weights districts) {}
    public record District(String name, int chance, int radius, int attempts, Weights families) {}
    public enum Kind { surface, industrial, deep }
    public record Family(String name, int rgb, Kind kind, int width, int length, int cover,
                         int thickness, int density, Weights ores) {
        public Geology.Profile profile(long seed) {
            return new Geology.Profile(seed,width,length,cover,thickness,density,0);
        }
    }
    public record Weights(List<String> ids, List<Integer> values, int total) {
        public int index(double unit) {
            int v=(int)(unit*total);
            for(int i=0;i<values.size();i++) if((v-=values.get(i))<0) return i;
            throw new IllegalArgumentException("Ожидается число в [0,1)");
        }
        public String pick(Random r) { return ids.get(index(r.nextDouble())); }
    }
    private static int number(String s,int min,int max) {
        int n=Integer.parseInt(s);
        if(n<min || n>max) throw new IllegalArgumentException(s+" вне "+min+"…"+max);
        return n;
    }
    private static int color(String s) {
        if(!s.matches("[a-fA-F0-9]{6}")) throw new IllegalArgumentException("RGB: "+s);
        return Integer.parseInt(s,16);
    }
    private static Weights weights(String text,Set<String> allowed) {
        List<String> ids=new ArrayList<>(); List<Integer> values=new ArrayList<>();
        int total=0;
        for(String pair:text.split(",",-1)) {
            String[] kv=pair.trim().split(":",-1);
            if(kv.length!=2 || !kv[0].matches("[A-Za-z0-9_-]+") || ids.contains(kv[0]) ||
                    (allowed!=null && !allowed.contains(kv[0])))
                throw new IllegalArgumentException("Неизвестный, повторный или неверный элемент: "+pair);
            int w=number(kv[1],1,100000);
            total=Math.addExact(total,w);ids.add(kv[0]);values.add(w);
        }
        return new Weights(List.copyOf(ids),List.copyOf(values),total);
    }
    private static String[] fields(String row,int n) {
        String[] parts=row.split("\\s*;\\s*",-1);
        if(parts.length!=n || parts[0].isBlank()) throw new IllegalArgumentException("Нужно полей: "+n);
        return parts;
    }
    public static RegionConfig load(Reader reader) throws IOException {
        Properties raw=new Properties(){
            @Override public synchronized Object put(Object k,Object v) {
                if(containsKey(k)) throw new IllegalArgumentException("Повтор ключа: "+k);
                return super.put(k,v);
            }
        };
        raw.load(reader);
        Map<String,String> rows=new TreeMap<>();
        raw.forEach((k,v)->rows.put(k.toString(),v.toString().strip()));
        if(!"2".equals(rows.remove("version"))) throw new IllegalArgumentException("Нужен профиль версии 2");
        long seed=Long.parseLong(rows.remove("seed"));
        int ps=number(rows.remove("provinceStep"),1024,16000);
        int ds=number(rows.remove("districtStep"),512,8192);
        Map<String,Family> families=new TreeMap<>();
        Map<String,District> districts=new TreeMap<>();
        Map<String,Province> types=new TreeMap<>();
        StringJoiner mix=new StringJoiner(",");
        for(String prefix:List.of("family","district","province")) {
            for(String key:List.copyOf(rows.keySet())) {
                if(!key.startsWith(prefix+".")) continue;
                String id=key.substring(prefix.length()+1), row=rows.remove(key);
                try {
                    if(!id.matches("[A-Za-z0-9_-]+")) throw new IllegalArgumentException("Неверный ID");
                    switch(prefix) {
                        case "family" -> {
                            String[] f=fields(row,9);
                            Weights ores=weights(f[8],null);
                            if(ores.ids.size()>12) throw new IllegalArgumentException("Максимум 12 компонентов");
                            var family=new Family(f[0],color(f[1]),Kind.valueOf(f[2]),number(f[3],8,144),
                                number(f[4],8,144),number(f[5],0,100),number(f[6],1,180),number(f[7],0,100),ores);
                            families.put(id,family);
                        }
                        case "district" -> {
                            String[] f=fields(row,5);
                            districts.put(id,new District(f[0],number(f[1],0,100),number(f[2],64,ds/2-96),
                                number(f[3],1,24),weights(f[4],families.keySet())));
                        }
                        case "province" -> {
                            String[] f=fields(row,4);
                            types.put(id,new Province(f[0],color(f[1]),weights(f[3],districts.keySet())));
                            mix.add(id+":"+f[2]);
                        }
                    }
                } catch(IllegalArgumentException ex) { throw new IllegalArgumentException(key+": "+ex.getMessage(),ex); }
            }
        }
        if(!rows.isEmpty()) throw new IllegalArgumentException("Лишние ключи: "+rows.keySet());
        return new RegionConfig(seed,ps,ds,weights(mix.toString(),types.keySet()),Map.copyOf(types),
                Map.copyOf(districts),Map.copyOf(families));
    }
}
