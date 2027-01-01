package su.tactics.geocolonies;

import java.util.*;
import net.minecraft.nbt.*;
import tsu.geology.mod.api.ExcavationPlan;
import static su.tactics.geocolonies.Planner.*;

/** Empty list is reserved for the module's unreadable-document lock. */
public record Project(List<Target> targets) {
    public static final int MAX_ZONES=1024;
    public Project {
        targets=List.copyOf(targets);
        if (targets.size()>MAX_ZONES) throw new IllegalArgumentException("too many zones");
        // Bound planning work even for edited NBT. Count grid cells, not blocks.
        long cells=0;
        for (var t:targets) {
            if (t.legacy()!=targets.getFirst().legacy()) throw new IllegalArgumentException("mixed schema");
            cells+=t.maxCells();
            if (cells>65536) throw new IllegalArgumentException("project grid too large");
        }
    }
    /** Returns the refusal reason, or null after installing the complete snapshot. */
    public static String issue(Desk desk,ExcavationPlan plan,Runnable consumePaper) {
        if (plan.status()==ExcavationPlan.Status.EMPTY) return "Нет целей по данным разведки";
        if (plan.status()!=ExcavationPlan.Status.OK) return "Источник разведки недоступен";
        if (plan.zones().size()>MAX_ZONES) return "Зон: "+plan.zones().size()+", максимум "+MAX_ZONES;
        final Project project;
        try {
            project=snapshot(plan);
        } catch (IllegalArgumentException ex) {
            return "Некорректные границы или слишком большая сетка проекта";
        }
        desk.geoSet(project);
        consumePaper.run();
        return null;
    }
    public static Project snapshot(ExcavationPlan plan) {
        if (plan.status()!=ExcavationPlan.Status.OK || plan.zones().size()>MAX_ZONES)
            throw new IllegalArgumentException("invalid plan");
        var result=new ArrayList<Target>();
        for (var zone:plan.zones()) {
            var a=zone.min(); var b=zone.max();
            result.add(new Target(new Point(a.getX(),a.getZ()),new Point(b.getX(),b.getZ()),
                a.getY(),b.getY(),zone.priority(),null));
        }
        return new Project(result);
    }
    public CompoundTag save() {
        var tag=new CompoundTag();
        tag.putInt("v",targets.getFirst().legacy()?1:2);
        var list=new ListTag();
        for (var t:targets) {
            var row=new CompoundTag();
            if (t.legacy()) {
                row.putIntArray("bounds",new int[]{t.min().x(),t.min().z(),t.bottom(),t.top()});
                row.putString("source",t.source());
            } else {
                row.putIntArray("bounds",new int[]{t.min().x(),t.bottom(),t.min().z(),
                    t.max().x(),t.top(),t.max().z(),t.priority()});
            }
            list.add(row);
        }
        tag.put("targets",list);
        return tag;
    }
    public static Project load(CompoundTag tag) {
        var list=tag.getList("targets",Tag.TAG_COMPOUND);
        int v=tag.getInt("v");
        if (!tag.contains("v",Tag.TAG_INT) || (v!=1 && v!=2) || list.isEmpty() || list.size()>MAX_ZONES)
            throw new IllegalArgumentException("document");
        var result=new ArrayList<Target>();
        for (int i=0;i<list.size();i++) {
            var row=list.getCompound(i);
            int[] b=row.getIntArray("bounds");
            if (v==1 && b.length==4) {
                var p=new Point(b[0],b[1]);
                String source=row.getString("source");
                result.add(new Target(p,p,b[2],b[3],source.startsWith("+?")?1:3,source));
            } else if (v==2 && b.length==7) {
                result.add(new Target(new Point(b[0],b[2]),new Point(b[3],b[5]),b[1],b[4],b[6],null));
            } else throw new IllegalArgumentException("bounds");
        }
        return new Project(result);
    }
}
