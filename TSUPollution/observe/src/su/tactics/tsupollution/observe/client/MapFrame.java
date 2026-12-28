package su.tactics.tsupollution.observe.client;

import java.util.List;
import su.tactics.tsupollution.observe.Cloud;

/** Cached only on the main client thread. This is the visible area, never a dimension total. */
record MapFrame(String dimension,long step,List<Cloud.Cell> tiles,double sum) {
    MapFrame(Cloud frame) {
        this(frame.dimension(),frame.step(),frame.tiles(),frame.tiles().stream().mapToDouble(Cloud.Cell::value).sum());
    }
    static int color(double c) {
        if(c>=100)return 0xc3b51d64;
        if(c>=30)return 0xb9ed3642;
        if(c>=15)return 0xaaff7326;
        if(c>=5)return 0x94ffc83c;
        if(c>=1)return 0x826ce2ab;
        return c>0?0x665bd7ff:0;
    }
}
