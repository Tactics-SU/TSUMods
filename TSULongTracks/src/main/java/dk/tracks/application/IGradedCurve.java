package dk.tracks.application;

import dk.tracks.domain.SmartGrade;

/** Read-only view shared by the client preview and the server's chunk planner. */
public interface IGradedCurve {
    SmartGrade longTracks$grade();
}
