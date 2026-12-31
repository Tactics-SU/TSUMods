package dk.tracks.application;

import dk.tracks.domain.GradeSettings;

/** One side of one player's session. Persistent settings and transient mode have different lifetimes. */
public interface IGradePlayer {
    GradeSettings settings();
    boolean holding();
    boolean mainHandRail();
    boolean selecting();
    boolean enabled();
    void setEnabled(boolean enabled);
    void store(GradeSettings settings);

    /** Server command. Invalid or unauthorized requests leave the previous settings untouched. */
    default void request(GradeSettings settings) {
        if (settings.valid() && holding()) {
            store(settings.modern());
        }
    }
}
