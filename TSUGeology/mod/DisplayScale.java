package tsu.geology.mod;

import net.minecraft.nbt.CompoundTag;

/** Per-receiver display settings. Stored measurements are never rewritten. */
record DisplayScale(int curve,int gain){
    static final String[] NAMES={"Лог","Линейная","tanh"};
    static final double[] POWER={.125,.25,.5,.75,1,1.5,2,3,4,8};
    static final DisplayScale DEFAULT=new DisplayScale(0,4);
    static DisplayScale read(CompoundTag t){
        int c=t.getInt("gpCurve"),g=t.contains("gpPower",3)?t.getInt("gpPower"):4;
        return c>=0&&c<NAMES.length&&g>=0&&g<POWER.length?new DisplayScale(c,g):DEFAULT;
    }
    void save(CompoundTag t){t.putInt("gpCurve",curve);t.putInt("gpPower",gain);}
    DisplayScale next(boolean power,int d){return power?new DisplayScale(curve,Math.floorMod(gain+d,POWER.length)):new DisplayScale(Math.floorMod(curve+d,NAMES.length),gain);}
    int value(RunSheet sheet,int i){
        int v=sheet.values[i];if(sheet.local||v< -100||sheet.raw.length==0)return v;
        double x=Float.intBitsToFloat(sheet.raw[i])*POWER[gain];
        double y=switch(curve){case 0->Math.copySign(Math.log1p(Math.abs(x))/Math.log(4),x);case 1->x/3;default->Math.tanh(x);};
        return (int)Math.round(100*Math.clamp(y,-1,1));
    }
    String label(){return NAMES[curve]+" ×"+POWER[gain];}
}
