package su.tactics.multiblocks.client;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import su.tactics.multiblocks.api.Cuboids;
import su.tactics.multiblocks.api.ExactBlueprint;

/** Drive the actual preview without creating a game window or rendering. */
public final class EmiSnapshotChecks {
    public static void slots(su.tactics.multiblocks.api.Blueprint plan){
        var widget=new EmiPluginImpl.Preview(plan);
        var one=widget.snapshot();
        widget.mouseClicked(10,90,0);
        widget.mouseClicked(90,90,1);
        var eight=widget.snapshot();
        assert eight.selection().roles().values().stream().filter("b"::equals).count()==9;
        assert one.selection().roles().values().stream().filter("empty"::equals).count()==7;
        widget.mouseClicked(90,90,0);
        assert widget.snapshot().selection().roles().values().stream().filter("empty"::equals).count()==7;
    }
    public static void run(Cuboids.Family family){
        var widget=new EmiPluginImpl.Preview(family.initial());
        ExactBlueprint.Source source=widget;
        var before=source.snapshot();
        for(int x:new int[]{10,10,60,120,120,120,120}) widget.mouseClicked(x,125,0);
        var full=source.snapshot();
        widget.mouseClicked(90,110,0);
        widget.camera.rotate(48,-20);
        assert widget.layer==1;
        var sliced=source.snapshot();
        assert before.size().equals(new BlockPos(4,4,4));
        assert sliced.size().equals(new BlockPos(6,5,8));
        assert sliced.selection().equals(full.selection());
        assert sliced.layout(Direction.SOUTH).size()==240;
        System.out.println("PASS: EMI widget resize, layer and camera independent snapshots");
    }
}
