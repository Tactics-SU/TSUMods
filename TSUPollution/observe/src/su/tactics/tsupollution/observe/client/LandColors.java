package su.tactics.tsupollution.observe.client;

import su.tactics.tsupollution.observe.LandFrame.Tile;

final class LandColors {
    static final int UNKNOWN=0x465b6470;
    static final int[][] PALETTE={{0x7031bc78,0x897fb953,0x9be0c04a,0xacd77934,0xbc8e442e},
                                 {0xabbc4534,0xaad87e36,0x90daca55,0x897eb64b,0x8442c290}};
    static final double[][] MIN={{0,.1,.25,.5,.75},{0,.125,.25,.5,.75}};
    static int color(int mode,Tile t){
        if(t.estimated())return UNKNOWN;
        double value=mode==1?t.damage():t.current()/4;
        int i=4;while(i>0&&value<MIN[mode-1][i])i--;
        return PALETTE[mode-1][i];
    }
    private LandColors(){}
}
