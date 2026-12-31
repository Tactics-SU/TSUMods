package dk.tracks.application;

import dk.tracks.domain.GradeSettings;

/** One side of one player's session. Persistent settings and transient mode have different lifetimes. */
public interface IGradePlayer {
    /** Reads saved settings or the configured defaults without writing player data. */
    GradeSettings settings();

    /** True for a non-spectator holding a rail in either hand. */
    boolean holding();

    /** Checks only the main hand, independently of spectator mode. */
    boolean mainHandRail();

    /** True when a non-spectator has chosen a start on the main-hand rail. */
    boolean selecting();

    /** Reads the transient smart mode for this session. */
    boolean enabled();

    /** Changes only this session. The caller checks selection before enabling. */
    void setEnabled(boolean enabled);

    /** Persists validated settings for this player. The caller checks authorization. */
    void store(GradeSettings settings);

    /** Server command. Unauthorized requests leave the previous settings untouched. */
    default void request(GradeSettings settings) {
        if (holding()) {
            store(settings.modern());
        }
    }
}
