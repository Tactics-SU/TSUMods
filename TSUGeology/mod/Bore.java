package tsu.geology.mod;

import java.util.*;
import java.util.function.IntFunction;
import net.minecraft.nbt.*;

/** Server thread. Target is an inclusive depth; the first block has depth zero. */
final class Bore {
    static final int CAP=64000,SPAN=8,MAX=512;
    static final String STOP="stop",AIR="air",FLUID="fluid",SOIL="soil",ROCK="rock",HARD="hard",LOST="lost";
    static final Set<String> MATERIALS=Set.of(AIR,FLUID,SOIL,ROCK,HARD,LOST);
    UUID id=UUID.randomUUID();
    final ArrayList<String> samples=new ArrayList<>();
    int energy,target=80,credit,quarter,packed,wait,rate;
    boolean run,fast,bottom,changed,unpackedStop;
    int size(){return samples.size();}
    static int limit(int rods,int collar,int floor){return Math.clamp(Math.min(rods*SPAN-1,collar-floor),-1,MAX-1);}
    static int wear(String s){return switch(s){case AIR,FLUID->0;case HARD->2;default->s.startsWith("+")?2:1;};}
    static int duration(String rock){return switch(rock){
        case AIR -> 4;case FLUID,SOIL -> 10;case HARD -> 30;case ROCK,LOST -> 20;default -> 36;
    };}
    boolean canPack(){return !run&&size()>0&&(size()>packed||unpackedStop);}
    enum Delivery { HOLD, RETURN_EMPTY, PACK }
    Delivery afterStep(boolean wasRunning){
        if(!wasRunning||run)return Delivery.HOLD;
        return canPack()?Delivery.PACK:Delivery.RETURN_EMPTY;
    }
    void packed(){packed=size();unpackedStop=false;}
    int status(){return bottom?8:size()>target?9:!run?0:wait!=0?wait:10;}
    void toggle(boolean creative){
        run=!run&&!bottom&&size()<=target;fast=run&&creative;wait=0;rate=0;
    }
    int step(int rods,IntFunction<String> read){
        rate=0;wait=0;
        int budget=fast?10:1;
        while(run&&!bottom&&budget>0){
            if(size()>target||size()>=MAX){run=false;changed=true;break;}
            if(size()>=rods*SPAN){wait=11;break;}
            if(!fast&&energy<2){wait=12;break;}
            var block=read.apply(size());
            if(block==null){wait=13;break;}
            if(block.equals(STOP)){
                unpackedStop=size()>0&&packed==size();bottom=true;run=false;changed=true;break;
            }
            int due=duration(block);
            // Legacy credit counts whole work units. One survival tick now buys 1/4 unit.
            if(fast){
                int ticks=Math.min(budget,Math.max(1,due-credit));
                budget-=ticks;credit+=ticks;rate+=ticks*8;
            }else{
                budget--;energy-=2;rate+=2;
                if(++quarter==4){quarter=0;credit++;}
            }
            if(credit>=due){samples.add(block);credit=quarter=0;if(size()>target)run=false;}
        }
        return rate;
    }
    CompoundTag log(){
        var tag=new CompoundTag();tag.putInt("v",1);tag.putUUID("well",id);
        var palette=new ListTag();var ids=new LinkedHashMap<String,Integer>();byte[] line=new byte[size()];
        for(int i=0;i<line.length;i++)line[i]=ids.computeIfAbsent(samples.get(i),s->ids.size()).byteValue();
        ids.keySet().forEach(s->palette.add(StringTag.valueOf(s)));
        tag.put("palette",palette);tag.putByteArray("line",line);tag.putBoolean("bottom",bottom);return tag;
    }
    CompoundTag save(){
        var t=log();t.putInt("energy",energy);t.putInt("target",target);t.putInt("credit",credit);t.putInt("quarter",quarter);t.putInt("packed",packed);
        if(unpackedStop)t.putBoolean("unpackedStop",true);
        t.putBoolean("run",run);t.putBoolean("fast",fast);return t;
    }
    static Bore load(CompoundTag t){
        if(t.getInt("v")!=1||!t.hasUUID("well")||!t.contains("line",Tag.TAG_BYTE_ARRAY)||!t.contains("palette",Tag.TAG_LIST))return null;
        var line=t.getByteArray("line");var palette=t.getList("palette",Tag.TAG_STRING);
        if(line.length>MAX||palette.size()>256)return null;
        var b=new Bore();b.id=t.getUUID("well");
        for(int i=0;i<palette.size();i++){
            var s=palette.getString(i);if(!MATERIALS.contains(s)&&!s.matches("[+][A-Za-z0-9_-]{1,64}"))return null;
        }
        for(byte v:line){int i=v&255;if(i>=palette.size())return null;b.samples.add(palette.getString(i));}
        b.energy=t.getInt("energy");b.target=t.getInt("target");b.credit=t.getInt("credit");b.packed=t.getInt("packed");
        if(b.target<0||b.target>=MAX||b.energy<0||b.energy>CAP||b.credit<0||b.credit>=36||b.packed<0||b.packed>b.size())return null;
        b.quarter=t.getInt("quarter");if(b.quarter<0||b.quarter>3)return null;
        b.bottom=t.getBoolean("bottom");
        b.unpackedStop=b.bottom&&b.size()>0&&b.size()==b.packed&&t.getBoolean("unpackedStop");
        b.run=t.getBoolean("run")&&!b.bottom&&b.size()<=b.target;b.fast=b.run&&t.getBoolean("fast");return b;
    }
}
