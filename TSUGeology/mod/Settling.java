package tsu.geology.mod;

import net.minecraft.nbt.CompoundTag;

/** A bounded second cursor. Never rewind the main route or pay for a scan. */
final class Settling {
    static final int BUDGET=64,MAX_PASSES=12;
    int start,depth=-1,index,delay,round;
    boolean changed,fan;
    int residual;
    boolean endsStroke(Pit.Shape shape,int oldDepth,int lane){
        return !active()||depth!=oldDepth||delay>0||Sweep.lane(shape.radius(depth),id(shape)).number()!=lane;
    }
    int id(Pit.Shape shape){int r=shape.radius(depth);return fan?Sweep.fanId(r,index):depth%2==0?index:shape.size(depth)-1-index;}
    Pit.Cell cell(Pit.Shape shape){return Pit.cell(shape.radius(depth),0,id(shape));}
    boolean waiting(){if(delay==0)return false;delay--;return true;}
    boolean checking(){return round>=MAX_PASSES;}
    boolean active(){return depth>=0;}
    void begin(int completed,boolean last){
        start=last?0:completed-1;depth=start;index=round=0;changed=false;residual=0;delay=last?40:10;
    }
    void advance(Pit.Shape shape,int completed,boolean removed){
        changed|=removed;
        if(++index<shape.size(depth))return;
        index=0;
        if(++depth<completed)return;
        if(changed&&!checking()){round++;depth=start;delay=20;changed=false;residual=0;}
        else depth=-1;
    }
    void save(CompoundTag t){
        if(active())t.putIntArray("settling",new int[]{start,depth,index,delay,round,changed?1:0,fan?1:0,residual});
    }
    void load(CompoundTag t,Pit.Shape shape,int completed){
        depth=-1;var a=t.getIntArray("settling");
        if((a.length!=6&&a.length!=8)||a[0]<0||a[1]<a[0]||a[1]>=completed||a[2]<0||a[2]>=shape.size(a[1]))return;
        start=a[0];depth=a[1];index=a[2];delay=Math.clamp(a[3],0,40);round=Math.clamp(a[4],0,MAX_PASSES);changed=a[5]!=0;
        fan=a.length==8&&a[6]!=0;residual=a.length==8?a[7]:0;
        if(a.length==6){depth=start;index=0;round=0;changed=false;delay=20;}
    }
}
