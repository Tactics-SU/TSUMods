package su.tactics.tsubiters.waves;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** A bounded handoff after ARRIVED, not a saved march or a source of ownership. */
public final class WaveArrival {
    static final String KEY = "tsubiters:wave_arrival";
    static final int TICKS = 600;
    private final UUID member, run;
    private final int wave;
    private int remaining;

    private WaveArrival(UUID member, UUID run, int wave, int remaining) {
        this.member = member;
        this.run = run;
        this.wave = wave;
        this.remaining = remaining;
    }

    // Only the confirmed terminal transition issues a new budget.
    static WaveArrival start(UUID member, UUID run, int wave) {
        return new WaveArrival(member, run, wave, TICKS);
    }

    boolean matches(UUID member, UUID run, int wave) {
        return this.member.equals(member) && this.run.equals(run) && this.wave == wave;
    }

    /** Called once per real server entity POST. False means drop the handoff. */
    public boolean post(boolean owned, boolean groupInFlight, boolean liveTarget) {
        if (!owned || liveTarget) remaining = 0;
        else if (remaining > 0 && !groupInFlight) --remaining;
        return remaining > 0;
    }

    public void save(CompoundTag entity) {
        if (remaining == 0) return;
        var tag = new CompoundTag();
        tag.putUUID("member", member);
        tag.putUUID("run", run);
        tag.putInt("wave", wave);
        tag.putInt("remaining", remaining);
        entity.put(KEY, tag);
    }

    public static WaveArrival read(CompoundTag entity, UUID member) {
        if (!entity.contains(KEY, Tag.TAG_COMPOUND)) return null;
        var tag = entity.getCompound(KEY);
        if (!tag.hasUUID("member") || !member.equals(tag.getUUID("member")) || !tag.hasUUID("run")
                || !tag.contains("wave", Tag.TAG_INT) || !tag.contains("remaining", Tag.TAG_INT)) return null;
        int wave = tag.getInt("wave"), remaining = tag.getInt("remaining");
        return wave >= 1 && wave <= WaveRules.MAX_WAVES && remaining >= 1 && remaining <= TICKS
                ? new WaveArrival(member, tag.getUUID("run"), wave, remaining) : null;
    }
}
