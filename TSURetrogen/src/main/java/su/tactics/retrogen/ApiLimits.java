package su.tactics.retrogen;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

final class ApiLimits {
    static final int MAX_RULES = 32, MAX_HEIGHT = 512, MAX_CHANGES = 1024;
    static final int ADMISSION_TICKS = 10;
    static final long RESTORE_NANOS = TimeUnit.SECONDS.toNanos(60);
    private static final int MAX_COOLDOWNS = 4096;

    record Key(ResourceKey<Level> dimension, long chunk) {}
    private record Deadline(Key key, long until) {}
    private final Map<Key,Deadline> cooldowns = new HashMap<>();
    private final ArrayDeque<Deadline> expirations = new ArrayDeque<>();
    private int lastTick;
    private boolean admitted;

    // Called only on the server thread. No per-chunk data for normal calls; no eviction of
    // unexpired cooldowns. Signed nanoTime differences also work through clock wrap.
    RetrogenApi.Result admit(Key key, boolean restore, int tick, long now) {
        while (!expirations.isEmpty() && expirations.getFirst().until - now <= 0) {
            cooldowns.remove(expirations.removeFirst().key);
        }
        if (restore) {
            var deadline = cooldowns.get(key);
            if (deadline != null) return new RetrogenApi.Result(RetrogenApi.Status.COOLDOWN, 0,
                    TimeUnit.NANOSECONDS.toMillis(deadline.until - now - 1) + 1);
            if (cooldowns.size() >= MAX_COOLDOWNS) return RetrogenApi.refused(RetrogenApi.Status.LIMIT);
        }
        if (admitted && Integer.compareUnsigned(tick - lastTick, ADMISSION_TICKS) < 0)
            return RetrogenApi.refused(RetrogenApi.Status.BUSY);
        admitted = true;
        lastTick = tick;
        if (restore) {
            var deadline = new Deadline(key, now + RESTORE_NANOS);
            cooldowns.put(key, deadline);
            expirations.addLast(deadline);
        }
        return null;
    }

    static final class Exceeded extends RuntimeException {}
    static final class ShapeBudget {
        private int work = 2_000_000, outputs;
        void spend(int units) { if ((work -= units) < 0) throw new Exceeded(); }
        void output() { if (++outputs > MAX_CHANGES) throw new Exceeded(); }
    }
}
