package su.tactics.research;

import java.util.function.Function;
import su.tactics.engineering.api.FixedLayout.Origin;

final class Selection {
    private Selection() {}
    enum Signal { UNKNOWN, NONE, CLUE, FRAME, COMPLETE }

    // Only a complete current layout wins a tie. Never break ties by registration order.
    static Origin resolve(Origin current,Function<Origin,Signal> inspect) {
        var existing=inspect.apply(current);
        if(existing==Signal.COMPLETE) return current;
        if(existing==Signal.UNKNOWN) return null;
        Origin complete=null,frame=null,clue=null;
        boolean frames=false,conflict=false;
        for(var candidate:Origin.values()) {
            switch(candidate==current ? existing : inspect.apply(candidate)) {
                case UNKNOWN -> { return null; }
                case COMPLETE -> {
                    if(complete!=null) return null;
                    complete=candidate;
                }
                case FRAME -> {
                    if(frame!=null) frames=true;
                    frame=candidate;
                }
                case CLUE -> {
                    if(clue!=null) conflict=true;
                    clue=candidate;
                }
                case NONE -> {}
            }
        }
        if(complete!=null) return complete;
        if(frame!=null) return frames ? null : frame;
        return conflict ? null : clue;
    }
    // Block states are canonical. Compare identities without hashing or serializing the world.
    static final class Changes {
        private final Object[] previous;
        private long next=Long.MIN_VALUE;
        private boolean initialized, pending;
        boolean unavailable;

        Changes(int size) { previous=new Object[size]; }

        boolean sample(long now,java.util.function.IntFunction<?> read) {
            if(now<next) return false;
            next=now+5;
            // Keep pending differences even if a later read crosses an unavailable chunk.
            for(int i=0;i<previous.length;i++) {
                var actual=read.apply(i);
                if(actual==null) {
                    unavailable=true;
                    if(!initialized) pending=true;
                    return false;
                }
                pending|=initialized && actual!=previous[i];
                previous[i]=actual;
            }
            boolean retry=pending;
            initialized=true;
            unavailable=pending=false;
            return retry;
        }
    }

}
