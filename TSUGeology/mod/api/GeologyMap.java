package tsu.geology.mod.api;

import java.util.List;

/** Client main thread only. Last downloaded pilot sheet (Overworld), empty before first
 * response or after disconnect. Read-only; does not trigger a network request. */
public final class GeologyMap {
    private GeologyMap() {}
    public static List<DepositMark> lastSheet(){return tsu.geology.mod.MapOverlay.snapshot();}
}
