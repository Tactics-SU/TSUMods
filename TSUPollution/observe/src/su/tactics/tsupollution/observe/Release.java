package su.tactics.tsupollution.observe;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import su.tactics.tsupollution.Ecology;
import su.tactics.tsupollution.Pollution;
import su.tactics.tsupollution.Ventilation.Exit;

/** A single confirmed production event can feed several atmospheric cells. */
final class Release {
    static void apply(Pollution field, Ecology ecology, Meter meter, Survey survey,
                      ServerLevel level, Vents vents, List<Exit> exits, double localPercent, BlockPos pos,
                      Meter.Source source, double raw, long units, Object machine, Object recipe) {
        if(!(localPercent>=0 && localPercent<=100))throw new IllegalArgumentException("ventilationLocalPercent");
        if(!Double.isFinite(raw) || raw<0)throw new IllegalArgumentException("raw");
        double local=exits.isEmpty()?raw:raw*(localPercent/100.);
        double dose=0,remaining=raw-local;
        int count=remaining>0?exits.size():0,cx=0,cz=0;
        // Index -1 is the uncaptured part, never a duct exhaust.
        for(int i=local>0?-1:0;i<count;i++) {
            var exit=i<0?null:exits.get(i);
            int x=exit==null?pos.getX():exit.target().x();
            int y=exit==null?pos.getY():exit.target().y();
            int z=exit==null?pos.getZ():exit.target().z();
            double share=i<0?local:remaining/(count-i);
            if(i>=0)remaining-=share;
            double part=field.emit(x,y,z,share);
            if(part==0)continue;
            // Survey.add below accounts for the last nonzero release.
            if(dose>0 && survey!=null)survey.outlet(cx,cz);
            dose+=part;
            cx=x>>4;cz=z>>4;
            ecology.request(cx,cz);
            if(exit!=null && vents!=null)vents.record(level,exit,part,field.elapsed());
        }
        meter.add(source,dose,units);
        if(survey!=null)survey.add(source,machine,recipe,dose,units,raw,cx,cz);
    }
}
