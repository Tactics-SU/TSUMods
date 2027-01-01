package su.tactics.drones;

import java.util.*;

/** Main-thread only. A claim is held until actual delivery or recall, not on the way home. */
final class Reservations<T> {
    private final Set<T> targets=new HashSet<>();
    private final Map<Slot,Integer> counts=new HashMap<>();
    private record Slot(UUID player,int index) {}

    final class Claim {
        private final T target;
        private final Slot slot;
        private boolean released;
        private Claim(T target,Slot slot) { this.target=target; this.slot=slot; }
        void release() {
            if (released) return;
            released=true;
            targets.remove(target);
            counts.compute(slot,(key,n)->n==1 ? null : n-1);
        }
    }

    boolean taken(T target) { return targets.contains(target); }
    Claim tryClaim(T target,UUID player,int slot,int available) {
        Slot key=new Slot(player,slot);
        int n=counts.getOrDefault(key,0);
        if (n>=available || !targets.add(target)) return null;
        counts.put(key,n+1);
        return new Claim(target,key);
    }
}
