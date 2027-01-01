import java.util.*;
import com.electronwill.nightconfig.core.CommentedConfig;
import net.minecraft.nbt.*;
import net.minecraft.core.BlockPos;
import tsu.geology.mod.api.*;
import static tsu.geology.mod.api.ExcavationPlan.Status.*;
import com.minecolonies.core.colony.buildings.modules.MinerLevelManagementModule;
import com.minecolonies.core.entity.ai.workers.util.*;
import su.tactics.geocolonies.*;
import static su.tactics.geocolonies.Planner.*;

class ModuleChecks {
    static CompoundTag node(int x) {
        var n=new CompoundTag();
        n.putInt("idX",x); n.putInt("idZ",0);
        n.putString("Style",x==0?"SHAFT":"BEND_LEFT");
        n.putString("Status",x==0?"COMPLETED":"AVAILABLE");
        if (x!=0) { n.putInt("ParentX",0); n.putInt("ParentZ",0); }
        return n;
    }
    static MinerLevel level(int y) {
        var tag=new CompoundTag();
        tag.putInt("Depth",y);
        var all=new ListTag();
        all.addAll(List.of(node(0),node(-7),node(7)));
        tag.put("Nodes",all);
        var open=new ListTag();
        open.addAll(List.of(node(-7),node(7)));
        tag.put("OpenNodes",open);
        return new MinerLevel(tag);
    }
    static CompoundTag save(MinerLevelManagementModule m) {
        var tag=new CompoundTag();
        m.serializeNBT(null,tag);
        return tag;
    }
    public static void main(String[] args) {
        var config=CommentedConfig.inMemory();
        LuckyOre.SPEC.correct(config);
        var loaded=net.neoforged.fml.config.TestConfig.wrap(config);
        LuckyOre.SPEC.acceptConfig(loaded);
        assert !LuckyOre.disabled();
        for (boolean flag:List.of(true,false)) {
            config.set("disableLuckyOre",flag);
            LuckyOre.SPEC.acceptConfig(loaded);
            assert LuckyOre.disabled()==flag;
        }
        System.out.println("Server config default off -> disable -> restore OK");
        var m=new MinerLevelManagementModule();
        var desk=(Desk)m;
        m.addLevel(level(24)); m.addLevel(level(17));
        assert desk.geoProject()==null && m.getActiveNode().getX()==-7;
        var project=new Project(List.of(new Target(new Point(21,0),new Point(21,0),17,19,3,null)));
        var old=new Project(List.of(new Target(new Point(-7,0),new Point(-7,0),18,18,3,"+Fe")));
        desk.geoSet(old);
        var before=save(m).getCompound("tsugeologycolonies");
        var zone=new ExcavationZone(new BlockPos(21,17,0),new BlockPos(21,19,0),3);
        int[] paper={2};
        Runnable consume=()->paper[0]--;
        var errors=new HashSet<String>();
        for (var rejected:List.of(new ExcavationPlan(EMPTY,List.of()),ExcavationPlan.estimate(null,List.of()),
                new ExcavationPlan(OK,Collections.nCopies(1184,zone)),
                new ExcavationPlan(OK,List.of(new ExcavationZone(BlockPos.ZERO,new BlockPos(10000,1,10000),2))))) {
            var reason=Project.issue(desk,rejected,consume);
            assert reason!=null && errors.add(reason);
            assert paper[0]==2 && old==desk.geoProject();
            assert before.equals(save(m).getCompound("tsugeologycolonies"));
        }
        assert Project.issue(desk,new ExcavationPlan(OK,List.of(zone)),consume)==null;
        assert paper[0]==1 && project.equals(desk.geoProject());
        System.out.println("Hut: 4 refusals preserved NBT and paper; OK replaced and charged once");
        var n=Route.select(m,Route.plan(m,-40,false));
        assert n.getX()==7 && n.getStyle()==MineNode.NodeType.TUNNEL;
        m.setCurrentLevel(0);
        assert m.getCurrentLevel().getDepth()==17 && m.getActiveNode()==n;
        var tag=save(m);
        m=new MinerLevelManagementModule();
        m.deserializeNBT(null,tag);
        desk=(Desk)m;
        assert project.equals(desk.geoProject());
        assert Route.select(m,Route.plan(m,-40,false)).equals(n);
        desk.geoSet(null);
        m.setCurrentLevel(0);
        assert m.getCurrentLevel().getDepth()==24 && m.getActiveNode().getX()==-7;
        assert !save(m).contains("tsugeologycolonies");
        tag.putInt("tsugeologycolonies",5);
        m=new MinerLevelManagementModule();
        m.deserializeNBT(null,tag);
        assert ((Desk)m).geoProject().targets().isEmpty();
        assert save(m).getInt("tsugeologycolonies")==5;
        System.out.println("Transformed module: stock -> document -> reload -> stock, malformed data OK");
    }
}
