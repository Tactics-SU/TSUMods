package tsu.geology.sim.api;

import java.util.function.Consumer;

/** One simulated station, one world. Subscribe, receive and unsubscribe on the simulation
 * thread (Swing EDT in the GUI). No replay. Consumers should not block or control the source.
 * The return value removes just this subscription. */
public interface GroundVibrations {
    /** Coordinates in blocks, timestamp in simulated seconds since opening this station,
     * intensity in (0,1] at the source. No propagation, targets or response policy implied. */
    record Pulse(int x,int y,int z,double seconds,double intensity) {}
    Runnable subscribe(Consumer<Pulse> receiver);
}
