package su.tactics.tsupollution.observe;

import net.minecraft.nbt.CompoundTag;

/** All component values are integers so /setblock and /data can drive QA scenes too. */
public record GeneratorSettings(int power,int smoke,int color,int mode) {
    public static final int OFF=0, ON=1, REDSTONE=2, LOW=3, MAX=10_000;
    public static final GeneratorSettings DEFAULT=new GeneratorSettings(0,60,1,OFF);
    public GeneratorSettings {
        if(power<0 || power>MAX || smoke<0 || smoke>100 || color<0 || color>3 || mode<OFF || mode>LOW)
            throw new IllegalArgumentException("generator settings");
    }
    public boolean needsSignal() { return mode==REDSTONE || mode==LOW; }
    public boolean running(boolean signal) { return mode==ON || (mode==REDSTONE && signal) || (mode==LOW && !signal); }
    public double dosePerTick() { return power*4.0/Meter.PERIOD; }
    void save(CompoundTag tag) {
        tag.putInt("PowerPE",power); tag.putInt("Smoke",smoke);
        tag.putInt("Color",color); tag.putInt("Mode",mode);
    }
    static GeneratorSettings load(CompoundTag tag) {
        try { return new GeneratorSettings(tag.getInt("PowerPE"),tag.getInt("Smoke"),tag.getInt("Color"),tag.getInt("Mode")); }
        catch(IllegalArgumentException ex) { return DEFAULT; }
    }
}
