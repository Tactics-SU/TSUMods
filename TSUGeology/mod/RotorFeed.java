package tsu.geology.mod;

import java.util.function.Predicate;

/** A working arc keeps its feed across gaps. Only a wholly empty pass may be skipped. */
final class RotorFeed {
    private int depth=Integer.MIN_VALUE,ring,pass;
    int ticks=2;
    void reset(){depth=Integer.MIN_VALUE;}
    boolean working(int layer,int radius,int round,Predicate<Pit.Cell> occupied){
        if(depth==layer&&ring==radius&&pass==round)return true;
        int start=Pit.area(radius-1),end=Pit.area(radius);
        for(int i=start;i<end;i++)if(occupied.test(Pit.cell(radius,0,i))){
            depth=layer;ring=radius;pass=round;return true;
        }
        return false;
    }
    int duration(boolean removed,int materialTicks){if(removed)ticks=materialTicks;return ticks;}
}
