package dk.trains.readout.domain;

public final class FillBar {
    private FillBar() {}

    public static int gauge(int stored, int limit, int width) {
        return (int) Math.min(width, (long) stored * width / limit);
    }
}
