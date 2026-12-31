package dk.trains.wagon.domain;

/** One contribution per physical slot. Count slots for intake and stack fractions for the model. */
public final class Occupancy {
    private final double[] fractions;
    private double volume;
    private int occupied;

    public Occupancy(int slots) {
        fractions = new double[slots];
    }

    public int slots() {
        return fractions.length;
    }

    public int occupied() {
        return occupied;
    }

    public void update(int slot, int count, int maximum) {
        double previous = fractions[slot];
        double next = count == 0 ? 0 : (double) count / maximum;
        if (previous == next) {
            return;
        }
        if (previous == 0) {
            occupied++;
        }
        if (next == 0) {
            occupied--;
        }
        fractions[slot] = next;
        volume = occupied == 0 ? 0 : volume + (next - previous);
    }

    public int groups(int limit, int groups) {
        if (occupied == 0) {
            return 0;
        }
        return Math.clamp((int) Math.ceil(volume * groups / limit - 1e-10), 1, groups);
    }
}
