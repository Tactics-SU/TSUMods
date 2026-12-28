package su.tactics.retrogen;

/** Server thread only. Refuses synchronous reentry through mod callbacks during either writer. */
final class MutationFence implements AutoCloseable {
    private static final ThreadLocal<MutationFence> HELD = new ThreadLocal<>();

    static MutationFence tryEnter() {
        if (held()) return null;
        var fence = new MutationFence();
        HELD.set(fence);
        return fence;
    }

    static boolean held() { return HELD.get() != null; }
    private MutationFence() {}
    @Override public void close() {
        if (HELD.get() != this) throw new IllegalStateException("Retrogen mutation fence mismatch");
        HELD.remove();
    }
}
