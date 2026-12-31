package dk.tracks.application;

import dk.tracks.domain.SmartGrade;
import java.util.Optional;

/** Read-only view shared by the client preview and the server's chunk planner. */
public interface IGradedCurve {
    /** Returns the immutable profile, or empty for a stock curve. Never changes the connection. */
    Optional<SmartGrade> longTracks$grade();
}
