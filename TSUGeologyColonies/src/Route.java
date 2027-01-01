package su.tactics.geocolonies;

import com.minecolonies.core.colony.buildings.modules.MinerLevelManagementModule;
import com.minecolonies.core.entity.ai.workers.util.*;
import com.minecolonies.api.util.Vec2i;
import su.tactics.geocolonies.mixin.LevelAccess;
import java.util.*;
import static su.tactics.geocolonies.Planner.*;

public final class Route {
    private static Point point(MineNode n) { return new Point(n.getX(),n.getZ()); }
    private static Floor floor(MinerLevel level) {
        var open=new HashSet<Point>();
        var faces=new ArrayList<Face>();
        for (var n:((LevelAccess)level).geoOpen()) {
            var parent=n.getParent();
            open.add(point(n));
            if (parent!=null && level.getNode(parent)!=null)
                faces.add(new Face(new Point(parent.getX(),parent.getZ()),point(n)));
        }
        // Reload creates separate instances for queue and node map. Coordinates are stable.
        var built=new HashSet<Point>();
        for (var n:level.getNodes().values()) if (!open.contains(point(n))) built.add(point(n));
        faces.removeIf(f->!built.contains(f.from()));
        return new Floor(level.getDepth(),faces,built);
    }

    public static Step plan(MinerLevelManagementModule module,int limit,boolean shaftAllowed) {
        var desk=(Desk)module;
        return choose(desk.geoProject().targets(),module.getLevels().stream().map(Route::floor).toList(),limit,shaftAllowed);
    }
    public static MineNode select(MinerLevelManagementModule module,Step step) {
        var desk=(Desk)module;
        var level=module.getLevels().stream().filter(l->l.getDepth()==step.y()).findFirst().orElseThrow();
        desk.geoSelect(module.getLevelId(level));
        var pos=step.face().to();
        var node=level.getNode(new Vec2i(pos.x(),pos.z()));
        var parent=level.getNode(node.getParent());
        // The parent is built (not queued), even if MC saved a detached activeNode.
        parent.setStatus(MineNode.NodeStatus.COMPLETED);
        node.setStyle(step.junction()?MineNode.NodeType.CROSSROAD:MineNode.NodeType.TUNNEL);
        module.setActiveNode(node);
        desk.geoStatus("Забой "+pos.x()+" / "+step.y()+" / "+pos.z()+" · P"+step.target().priority());
        return node;
    }
}
