package dk.trains.wagon.domain;

/** Capacity constrains intake only. Saved amounts may exceed the current limit. */
public final class Capacity {
    private Capacity() {}

    public static int whole(int configured) {
        return configured / 4 * 4;
    }

    public static int intake(int limit, int stored, int offered) {
        return Math.max(0, Math.min(limit - stored, offered));
    }

    public static boolean acceptsSlot(int limit, int occupied, int index, boolean empty) {
        return empty ? index < limit && occupied < limit : occupied <= limit;
    }
}
