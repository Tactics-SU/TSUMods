package su.tactics.engineering.api;

import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;

/** Outward normal at the controller, minimum shaft speed and stress per RPM. */
public record FixedLayout(Direction front, float minRpm, float impact, net.minecraft.world.level.block.Block module,
                          int maxInputs, int ticksPerWork, Origin origin) {
    /** X increases to the right as seen from outside the front wall; z is always zero. */
    public enum Origin implements StringRepresentable {
        LEGACY("legacy",1,0),
        LOWER_LEFT("lower_left",1,1), LOWER_RIGHT("lower_right",2,1),
        UPPER_LEFT("upper_left",1,2), UPPER_RIGHT("upper_right",2,2);

        private final String name;
        private final int x,y;
        Origin(String name,int x,int y) { this.name=name; this.x=x; this.y=y; }
        public String getSerializedName() { return name; }
        public int x() { return x; }
        public int y() { return y; }
    }

    public FixedLayout(Direction front,float minRpm,float impact,net.minecraft.world.level.block.Block module,
                       int maxInputs,int ticksPerWork) {
        this(front,minRpm,impact,module,maxInputs,ticksPerWork,Origin.LEGACY);
    }
    /** Base plate for existing, non-volume consumers. */
    public FixedLayout(Direction front,float minRpm,float impact) {
        this(front,minRpm,impact,null,1,1);
    }
    public FixedLayout {
        if (origin==null || module==null && origin!=Origin.LEGACY) throw new IllegalArgumentException("Invalid origin");
        if (maxInputs<1 || maxInputs>4 || ticksPerWork<1 || !front.getAxis().isHorizontal() || !Float.isFinite(minRpm) || minRpm <= 0
            || !Float.isFinite(impact) || impact <= 0) throw new IllegalArgumentException();
    }
}
