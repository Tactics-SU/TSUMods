package consumer;
import tsu.geology.mod.api.GroundPulse;
public final class Receiver {
    public int count;
    public void pulse(GroundPulse e){
        if(e.source().getX()!=-1024||e.tick()%40!=0||e.intensity()!=1.0/3)throw new AssertionError();
        count++;
    }
}
