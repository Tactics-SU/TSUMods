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
                      ServerLevel level, Vents vents, List<Exit> exits, BlockPos pos,
                      Meter.Source source, double raw, long units, Object machine, Object recipe) {
        double dose=0,remaining=raw;
        int count=Math.max(1,exits.size()),cx=0,cz=0;
        for(int i=0;i<count;i++) {
            var exit=exits.isEmpty()?null:exits.get(i);
            int x=exit==null?pos.getX():exit.target().x();
            int y=exit==null?pos.getY():exit.target().y();
            int z=exit==null?pos.getZ():exit.target().z();
            double share=remaining/(count-i);
            remaining-=share;
            double part=field.emit(x,y,z,share);
            dose+=part;
            cx=x>>4;cz=z>>4;
            if(part>0) {
                ecology.request(cx,cz);
                if(exit!=null && vents!=null)vents.record(level,exit,part,field.elapsed());
                if(i+1<count && survey!=null)survey.outlet(cx,cz);
            }
        }
        meter.add(source,dose,units);
        if(survey!=null)survey.add(source,machine,recipe,dose,units,raw,cx,cz);
    }
}
