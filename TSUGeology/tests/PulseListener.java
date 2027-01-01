package consumer;

import tsu.geology.sim.api.GroundVibrations;
import java.util.ArrayList;
import java.util.List;

/** Deliberately compiled outside the simulator package. */
public final class PulseListener implements AutoCloseable {
    public final List<GroundVibrations.Pulse> received=new ArrayList<>();
    private final Runnable unsubscribe;
    public PulseListener(GroundVibrations source){unsubscribe=source.subscribe(received::add);}
    public void close(){unsubscribe.run();}
}
