package su.tactics.tsupollution;

/** A channel of a machine, precomputed at configuration time. Quantities use the same unit. */
public record Emission(Channel channel, double perMinute, double nominalQuantityPerMinute) {
    public enum Channel { BURN, PROCESS }

    public Emission {
        java.util.Objects.requireNonNull(channel);
        nonnegative(perMinute);
        if (nonnegative(nominalQuantityPerMinute) == 0) throw new IllegalArgumentException("zero nominal");
    }

    /** Local fuel factor for BURN, recipe factor for PROCESS. Global scaling belongs to Pollution. */
    public double dose(double consumed, double factor) {
        nonnegative(consumed);
        nonnegative(factor);
        if (factor == 0 || perMinute == 0) return 0;
        return nonnegative(perMinute * (consumed / nominalQuantityPerMinute) * factor);
    }

    static double nonnegative(double value) {
        if (!(value >= 0 && Double.isFinite(value))) throw new IllegalArgumentException("invalid amount: " + value);
        return value;
    }
}
