package dk.trains.wagon.domain;

import java.util.function.IntPredicate;

/** Persistent layout: four two-bit cargo kinds and two flags for adjacent pairs. */
public record SectionPlan(int code) {
    public int kind(int index) {
        return code >> (2 * index) & 3;
    }

    public boolean joined(int half) {
        return (code & (256 << half)) != 0;
    }

    public boolean valid() {
        return code >= 0
                && code < 1024
                && (!joined(0) || kind(0) == kind(1))
                && (!joined(1) || kind(2) == kind(3));
    }

    public SectionPlan cycle(int index, IntPredicate enabled) {
        for (int step = 1; step <= 4; step++) {
            int next = (kind(index) + step) % 4;
            if (enabled.test(next)) {
                int shift = 2 * index;
                return new SectionPlan(
                        (code & ~(3 << shift) & ~(256 << (index / 2))) | next << shift);
            }
        }
        return this;
    }

    public SectionPlan toggle(int half) {
        var next = new SectionPlan(code ^ (256 << half));
        return next.valid() ? next : this;
    }
}
