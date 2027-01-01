import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import tsu.geology.mod.api.*;
import su.tactics.geocolonies.*;
import static tsu.geology.mod.api.ExcavationPlan.Status.*;
import static su.tactics.geocolonies.Planner.*;

class Checks {
    static ExcavationZone zone(int a,int b,int y,int p) {
        return new ExcavationZone(new BlockPos(a,y,0),new BlockPos(b,y,0),p);
    }
    static Project project(ExcavationZone... zones) {
        return Project.snapshot(new ExcavationPlan(OK,List.of(zones)));
    }
    static void reject(Runnable op) {
        try { op.run(); throw new AssertionError("accepted invalid data"); }
        catch (IllegalArgumentException expected) {}
    }
    static void legacy() {
        var old=new CompoundTag(); old.putInt("v",1);
        var rows=new ListTag(); old.put("targets",rows);
        for (String source:List.of("+?MAG:42/32@id","+Fe")) {
            var row=new CompoundTag(); row.putString("source",source);
            row.putIntArray("bounds",source.startsWith("+?")?new int[]{-21,0,-64,319}:new int[]{21,0,16,20});
            rows.add(row);
            var doc=Project.load(old);
            assert old.equals(doc.save());
            assert choose(doc.targets(),List.of(level),0).face().equals(rows.size()==1?west:east);
        }
        rows.getCompound(0).remove("source"); reject(()->Project.load(old));
    }
    static final Point origin=new Point(0,0);
    static final Face west=new Face(origin,new Point(-7,0)),east=new Face(origin,new Point(7,0));
    static final Floor level=new Floor(17,List.of(west,east),Set.of(origin));
    public static void main(String[] args) {
        var unavailable=ExcavationPlan.estimate(null,List.of());
        assert unavailable.status()==UNAVAILABLE;
        reject(()->Project.snapshot(unavailable));
        reject(()->Project.snapshot(new ExcavationPlan(EMPTY,List.of())));
        var point=zone(21,21,18,3);
        assert Project.snapshot(new ExcavationPlan(OK,Collections.nCopies(1024,point))).targets().size()==1024;
        reject(()->Project.snapshot(new ExcavationPlan(OK,Collections.nCopies(1184,point))));
        var a=new BlockPos.MutableBlockPos(10,-32,7);
        var zones=new ArrayList<>(List.of(new ExcavationZone(a,a.above(2),3)));
        var api=new ExcavationPlan(OK,zones);
        var doc=Project.snapshot(api); a.set(0,0,0); zones.clear();
        assert doc.targets().equals(List.of(new Target(new Point(10,7),new Point(10,7),-32,-30,3,null)));
        assert Project.load(doc.save()).equals(doc);
        var broken=doc.save(); broken.getList("targets",Tag.TAG_COMPOUND).getCompound(0).putIntArray("bounds",new int[]{1,2,3,0,4,5,3});
        reject(()->Project.load(broken));
        legacy();
        var t=project(point).targets();
        assert choose(t,List.of(),-40).action()==Action.SHAFT;
        assert choose(t,List.of(level),48).action()==Action.NEED_DEPTH;
        assert choose(t,List.of(new Floor(17,List.of(),Set.of(origin))),0).action()==Action.BLOCKED;
        assert !choose(t,List.of(level),0).junction();
        var low=zone(-7,-7,18,2);
        var pair=project(low,point).targets();
        assert choose(pair,List.of(level),0).equals(choose(pair.reversed(),List.of(level),0));
        assert choose(pair,List.of(level),0).face().equals(east);
        assert choose(pair,List.of(new Floor(17,List.of(west),Set.of(origin))),0).face().equals(west);
        assert choose(project(low,zone(21,21,18,2)).targets(),List.of(level),0).face().equals(west);
        var deeper=project(low,zone(21,21,-20,3)).targets();
        assert choose(deeper,List.of(level),-40).action()==Action.SHAFT;
        assert choose(deeper,List.of(level),-40,false).face().equals(west);
        assert choose(deeper,List.of(level),0).face().equals(west);
        var cover=project(zone(-3,10,18,2),zone(4,4,18,3),zone(4,4,18,2)).targets();
        var step=choose(cover,List.of(level),0);
        assert step.target().priority()==3 && step.junction() && step.face().equals(east);
        var done=new Floor(17,List.of(west),Set.of(origin,east.to()));
        assert choose(cover,List.of(done),0).action()==Action.FINISHED;
        assert choose(project(zone(-16,16,18,1)).targets(),List.of(level),0).action()==Action.FINISHED;
        assert choose(project(zone(-16,16,18,2)).targets(),List.of(level),0).action()==Action.NODE;
        var deep=new Floor(10,List.of(west,east),Set.of(origin));
        var vertical=project(new ExcavationZone(new BlockPos(7,11,0),new BlockPos(7,18,0),2)).targets();
        assert choose(vertical,List.of(deep,done),0).y()==10;
        // Independent block-by-block oracle: one missing cell at a time, shifted grid, negative coordinates.
        for (int p=1;p<=3;p++) {
            var box=new ExcavationZone(new BlockPos(-17,18,-9),new BlockPos(5,18,15),p);
            var targets=project(box).targets();
            var expected=new HashSet<Point>();
            for (int x=-17;x<=5;x++) for (int z=-9;z<=15;z++) {
                if (p==1 && (x!=-6 || z!=3)) continue;
                for (int i=-26;i<=16;i+=7) for (int j=-19;j<=23;j+=7)
                    if (Math.abs(x-i)<=3 && Math.abs(z-j)<=3) expected.add(new Point(i,j));
            }
            expected.add(new Point(-26,-19));
            assert choose(targets,List.of(new Floor(17,List.of(),expected)),0).action()==Action.FINISHED;
            for (var missing:expected) {
                if (missing.x()==-26) continue;
                var built=new HashSet<>(expected); built.remove(missing);
                var parent=new Point(missing.x()-7,missing.z()); built.add(parent);
                var f=new Floor(17,List.of(new Face(parent,missing)),built);
                assert choose(targets,List.of(f),0).action()==Action.NODE:missing;
            }
        }
        System.out.println("Excavation 0.20 API, limits, grid oracle, priorities, NBT v1/v2 OK");
    }
}
