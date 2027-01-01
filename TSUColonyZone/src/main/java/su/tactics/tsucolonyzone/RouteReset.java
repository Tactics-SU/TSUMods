package su.tactics.tsucolonyzone;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.entity.pathfinding.PathFindingStatus;
import com.minecolonies.core.entity.pathfinding.navigation.MinecoloniesAdvancedPathNavigate;
import com.minecolonies.core.entity.pathfinding.pathresults.PathResult;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;

/** Server-thread only. A manual request is tied to a selection and the navigator's existing route. */
public final class RouteReset {
    public interface Target {
        Outcome tsucolonyzone$resetRoutes(Selection selection);
    }

    public enum Outcome { NONE, RESET, CHECK_RESULT, WAIT_DISMOUNT, RESET_AND_CHECK, WAIT_AND_CHECK }
    @FunctionalInterface public interface ActiveReset { void stop(boolean keepPending); }
    public record Selection(ServerLevel level, IColony colony, BlockPos anchor, AABB volume) {
        private boolean stillApplies(AbstractEntityCitizen citizen) {
            if (citizen.level() != level || !citizen.isAlive() || citizen.getCitizenColonyHandler().getColony() != colony) return false;
            // Delays can outlast an anchor chunk's residency. Read SavedData, never load the chunk.
            Zone saved = ZoneStore.get(level).at(anchor);
            if (saved == null || !volume.equals(saved.volume())) return false;
            return !level.hasChunkAt(anchor) || (level.getBlockState(anchor).getBlock() instanceof MarkerBlock &&
                IColonyManager.getInstance().getColonyByPosFromWorld(level, anchor) == colony);
        }
    }
    record Counts(int reset, int checking, int dismount) {}

    static Counts resetLoaded(ServerLevel level, IColony colony, Zone zone) {
        var selection = new Selection(level, colony, zone.anchor(), zone.volume());
        int reset = 0, checking = 0, dismount = 0;
        for (var entity : level.getAllEntities()) {
            if (!(entity instanceof AbstractEntityCitizen citizen) || citizen.level() != level || !citizen.isAlive() ||
                citizen.getCitizenColonyHandler().getColony() != colony || !(citizen.getNavigation() instanceof Target target)) continue;
            switch (target.tsucolonyzone$resetRoutes(selection)) {
                case RESET -> reset++;
                case CHECK_RESULT -> checking++;
                case WAIT_DISMOUNT -> dismount++;
                case RESET_AND_CHECK -> { reset++; checking++; }
                case WAIT_AND_CHECK -> { dismount++; checking++; }
                case NONE -> { }
            }
        }
        return new Counts(reset, checking, dismount);
    }

    private final Checks active = new Checks();
    private final Checks pending = new Checks();

    public Outcome request(MinecoloniesAdvancedPathNavigate nav, Selection selection, ActiveReset stopActive) {
        if (!(nav.getOurEntity() instanceof AbstractEntityCitizen citizen)) return Outcome.NONE;
        Path path = nav.getPath();
        return request(nav.getPathResult(), path, citizen.getVehicle() != null, selection,
            blocked(citizen, path, selection), stopActive);
    }

    Outcome request(PathResult<?> result, Path path, boolean mounted, Selection selection, boolean intersects, ActiveReset stopActive) {
        // Inspect both slots. A public moveTo(Path, double) may have installed a Path while a job is pending.
        // In particular, do not call isDone() on PathResult: that processes its Future.
        boolean checking = awaitingAccept(result);
        if (checking) pending.mark(result, null, selection);
        if (!intersects) return checking ? Outcome.CHECK_RESULT : Outcome.NONE;
        if (mounted) {
            active.mark(result, path, selection);
            return checking ? Outcome.WAIT_AND_CHECK : Outcome.WAIT_DISMOUNT;
        }
        active.clear();
        stopActive.stop(checking);
        return checking ? Outcome.RESET_AND_CHECK : Outcome.RESET;
    }

    /** Called at the private accept hook, after MineColonies itself obtains the Future result. */
    public boolean beforeAccept(MinecoloniesAdvancedPathNavigate nav) {
        PathResult<?> result = nav.getPathResult();
        if (!pending.matches(result, null) || !(nav.getOurEntity() instanceof AbstractEntityCitizen citizen)) return false;
        Path candidate = result.getPath();
        return beforeAccept(result, citizen.getVehicle() != null,
            selection -> selection.stillApplies(citizen) && blocked(citizen, candidate, selection));
    }

    boolean beforeAccept(PathResult<?> result, boolean mounted, Predicate<Selection> blocked) {
        return pending.rejectBeforeAccept(result, mounted, blocked);
    }

    public void afterAccept(MinecoloniesAdvancedPathNavigate nav) {
        afterAccept(nav.getPathResult(), nav.getPath());
    }

    void afterAccept(PathResult<?> result, Path path) {
        pending.bindAccepted(result, path);
        if (path != null && pending.matches(result, path)) {
            if (!active.matches(result, path)) active.clear();
            // Pending marks have just been revalidated against the saved zones.
            active.selections.putAll(pending.selections);
            active.result = result;
            active.path = path;
            pending.clear();
        }
    }

    public boolean beforeTick(MinecoloniesAdvancedPathNavigate nav, ActiveReset stopActive) {
        if ((active.empty() && pending.empty()) || !(nav.getOurEntity() instanceof AbstractEntityCitizen citizen)) return false;
        Path path = nav.getPath();
        return beforeTick(nav.getPathResult(), path, citizen.getVehicle() != null,
            selection -> selection.stillApplies(citizen) && blocked(citizen, path, selection), stopActive);
    }

    boolean beforeTick(PathResult<?> result, Path path, boolean mounted, Predicate<Selection> blocked, ActiveReset stopActive) {
        boolean checking = awaitingAccept(result);
        if (!checking || !pending.matches(result, null)) pending.clear();
        if (!active.rejectAfterDismount(result, path, mounted, blocked)) return false;
        stopActive.stop(checking);
        return true;
    }

    private static boolean awaitingAccept(PathResult<?> result) {
        // The 1.1.1420 navigator installs only null or a job's own result.
        return result != null && (result.isComputing() || result.getStatus() == PathFindingStatus.CALCULATION_COMPLETE);
    }

    private static boolean blocked(AbstractEntityCitizen citizen, Path path, Selection selection) {
        return PathPolicy.blocksRemainingPath(path, citizen.position(), citizen.getBbWidth() / 2.0,
            citizen.getBbHeight(), selection.volume);
    }

    /** Stores only request marks, never planning data. A null marked path means awaiting accept. */
    static final class Checks {
        private PathResult<?> result;
        private Path path;
        private final Map<BlockPos, Selection> selections = new HashMap<>();

        boolean empty() { return selections.isEmpty(); }
        boolean matches(PathResult<?> current, Path currentPath) {
            return !empty() && result == current && path == currentPath;
        }
        void clear() {
            selections.clear();
            result = null;
            path = null;
        }
        void mark(PathResult<?> current, Path currentPath, Selection selection) {
            if (!matches(current, currentPath)) clear();
            result = current;
            path = currentPath;
            selections.put(selection.anchor, selection);
        }
        boolean rejectBeforeAccept(PathResult<?> current, boolean mounted, Predicate<Selection> blocked) {
            if (!matches(current, null)) return false;
            if (mounted) {
                // Keep only actual intersections and let vanilla accept; bind the Path it
                // installed (which may not be the same object as the worker's result).
                selections.values().removeIf(selection -> !blocked.test(selection));
                if (empty()) clear();
                return false;
            }
            return checkAndClear(blocked);
        }
        void bindAccepted(PathResult<?> current, Path acceptedPath) {
            if (!matches(current, null)) return;
            if (acceptedPath == null || acceptedPath.isDone()) clear();
            else path = acceptedPath;
        }
        boolean rejectAfterDismount(PathResult<?> current, Path currentPath, boolean mounted, Predicate<Selection> blocked) {
            if (empty()) return false;
            if (result != current) { clear(); return false; }
            if (path == null) {
                // Pending: only the accept hook may act on it. Drop a failed/cancelled calculation.
                if (!awaitingAccept(current)) clear();
                return false;
            }
            if (path != currentPath || path.isDone()) { clear(); return false; }
            return !mounted && checkAndClear(blocked);
        }
        private boolean checkAndClear(Predicate<Selection> blocked) {
            boolean hit = selections.values().stream().anyMatch(blocked);
            clear();
            return hit;
        }
    }
}
