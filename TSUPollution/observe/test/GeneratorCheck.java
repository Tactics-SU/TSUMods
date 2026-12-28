package su.tactics.tsupollution.observe;

import java.util.Arrays;
import net.minecraft.nbt.CompoundTag;
import su.tactics.tsupollution.Pollution;
import static su.tactics.tsupollution.observe.Meter.Source.*;

public final class GeneratorCheck {
    private static void adjustments() throws Exception {
        for(int mode=0;mode<4;mode++) {
            var s=new GeneratorSettings(7,42,3,mode);
            var tag=new CompoundTag();s.save(tag);
            assert GeneratorSettings.load(tag).equals(s);
            assert s.needsSignal()==(mode>=2);
            assert s.running(false)==(mode==1 || mode==3);
            assert s.running(true)==(mode==1 || mode==2);
        }
        var p=new Pollution("trial");p.multiplier(2);
        p.addAir(-1,-1,50);p.addAir(-2,-1,7);p.addAir(0,0,8);
        p.emit(-1,64,-1,3);p.emit(0,64,0,5);
        assert p.clearAir(-1,-1,0)==56 && p.peak()==8 && p.total()==15 && p.pending()==10;
        assert p.clearAir(-1,-1,1)==7 && p.concentration(0,0)==8;
        p=Pollution.restore(p.snapshot());assert p.clearAir(-1,-1,1)==0;
        assert p.clearAllAir()==18 && p.peak()==0 && p.pending()==0 && p.total()==0;
        for(int n=0;n<40;n++)p.tick();assert p.storage().cells()==0;
        var m=new Meter();m.adjust(65,81);var copy=new Meter();copy.restoreAdmin(m.adminSnapshot());
        assert copy.closeMinute(p).contains("adminAdd=65.0 adminClear=81.0");
        assert !copy.closeMinute(p).contains("adminAdd") && copy.total(p).contains("adminClear=81.0");
        assert Arrays.equals(copy.snapshot(),new Meter().snapshot());
        System.out.println("PASS four modes, admin add/clear, disk, pending, multiplier, empty next step, snapshots");
    }
    public static void main(String[] args) throws Exception {
        adjustments();
        var meter=new Meter(); var survey=new Survey(0); var field=new Pollution("test");
        var generator=new GeneratorSettings(64,0,2,2);
        assert !generator.running(false) && generator.running(true);
        assert !GeneratorSettings.DEFAULT.running(true);
        var film=new GeneratorSettings(0,100,3,1);
        assert film.running(false) && film.dosePerTick()==0;
        for(int pe:new int[]{0,1,10,64,100,500,1000,10000}) {
            var s=new GeneratorSettings(pe,100,0,1);
            var tag=new CompoundTag();s.save(tag);assert GeneratorSettings.load(tag).equals(s);
            tag.putInt("PowerPE",-1);assert GeneratorSettings.load(tag).equals(GeneratorSettings.DEFAULT);
            assert Math.abs(s.dosePerTick()*1200-4*pe)<1e-8;
        }
        field.multiplier(1.5);
        for(int i=1;i<=1200;i++) {
            double raw=generator.dosePerTick(); double dose=field.emit(-1,64,0,raw);
            survey.add(GENERATOR,"tsupollution:pollution_generator",null,dose,1,raw,-1,0);
            meter.add(GENERATOR,dose,1); field.tick();
            if(i==777) {
                var copy=new Meter();copy.restore(meter.snapshot(),meter.last());
                assert copy.calls(GENERATOR)==0;
                copy.restoreGenerator(meter.generatorSnapshot());meter=copy;
            }
        }
        assert Arrays.equals(meter.snapshot(),new Meter().snapshot());
        // Independent full minute from the .66 furnace stand: BURN 192 + SMELT 64.
        assert Math.abs(meter.dose(GENERATOR)/1.5-(192.+64))<1e-8;
        assert meter.closeMinute(field).contains("GENERATOR=384.00000/1200/1200");
        assert meter.closeMinute(field).contains("GENERATOR=0.00000/0/0");
        assert meter.calls(GENERATOR)==1200;
        var text=survey.close(field);
        assert text.contains("raw_PE=0.00000") && text.contains("generator_PE=64.00000"):text;
        assert survey.close(field).contains("generator_PE=0.00000");
        var first=new GeneratorSettings(32,100,0,1);
        var second=new GeneratorSettings(64,0,1,2);
        var scene=new Pollution("scene");
        double emitted=0;
        for(int tick=0;tick<1200;tick++) {
            emitted+=scene.emit(0,64,0,first.dosePerTick());
            if(second.running(tick<600))emitted+=scene.emit(16,64,0,second.dosePerTick());
            scene.tick();
        }
        assert Math.abs(emitted-256)<1e-8;
        System.out.println("PASS generator presets, smoke only, signal, NBT, 64 PE, multiplier, meter restart + survey, two units");
    }
}
