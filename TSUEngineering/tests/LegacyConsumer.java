import net.minecraft.core.Direction;
import su.tactics.engineering.api.FixedLayout;

/** Compile against the unchanged 0.4.1 JAR, execute with only the candidate. */
public class LegacyConsumer {
    public static void main(String[] args) {
        var flat=new FixedLayout(Direction.NORTH,8,4);
        var full=new FixedLayout(Direction.EAST,12,2,null,4,2);
        if(flat.front()!=Direction.NORTH || flat.module()!=null || flat.maxInputs()!=1 || flat.ticksPerWork()!=1
                || full.front()!=Direction.EAST || full.minRpm()!=12 || full.impact()!=2 || full.maxInputs()!=4
                || full.ticksPerWork()!=2 || full.module()!=null)throw new AssertionError();
        System.out.println("LegacyConsumer: both constructors and six accessors PASS");
    }
}
