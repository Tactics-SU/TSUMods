package su.tactics.research;

import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/** Small visual snapshot, never authoritative for research. The static face is 32 × 32. */
record Display(int camera,int field) {
    static final Display OFF=new Display(0,0);
    static Display of(int camera,ResourceLocation type) {
        if(camera==0) return OFF;
        int field=Rules.MECHANICS.equals(type)?1:Rules.METALLURGY.equals(type)?2:Rules.ELECTRICS.equals(type)?3:0;
        return new Display(camera,field);
    }
    CompoundTag packet() {
        var tag=new CompoundTag();
        tag.putByte("camera",(byte)camera);
        tag.putByte("field",(byte)field);
        return tag;
    }
    static Display read(CompoundTag tag) {
        int state=tag.getByte("camera"), field=tag.getByte("field");
        return state==1 || state==2 ? new Display(state,field>=1 && field<=3?field:0) : OFF;
    }
    // Horizontal coordinate measured from the outside, just clear of the face to avoid z-fighting.
    static float x(Direction face,float u) { return .5f+.501f*face.getStepX()+u*face.getStepZ(); }
    static float z(Direction face,float u) { return .5f+.501f*face.getStepZ()-u*face.getStepX(); }
}
