package su.tactics.tsubiters.breach;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import su.tactics.tsubiters.Biter;

/** Server-thread only. Shared work is scoped to the actual block and level, not to FTB teams. */
@EventBusSubscriber(modid = "tsubiters")
public final class BiterBreach {
    private static final int PREVIEW_LIMIT = 32, REVIEW_LIMIT = 8, PROBE_LIMIT = 2, WORK_LIMIT = 32;
    private static final int SITE_LIMIT = 32, VOTES_PER_BLOCK = 3, SWINGS_PER_GOAL = 8;
    private static final int SWING_TICKS = 6, PROBE_TTL = 12;
    private static final Map<ServerLevel, Field> FIELDS = new WeakHashMap<>();
    private static int crackId = Integer.MIN_VALUE;

    private BiterBreach() {}

    /** Local passage objective; true only while a real, reachable block is being worked. */
    public static boolean tick(PathfinderMob biter, BlockPos goal) {
        if (!(biter instanceof Biter) || !(biter.level() instanceof ServerLevel level) || goal == null
                || !biter.isAlive() || biter.isRemoved()
                || !biter.onGround() || Math.abs(biter.getY() - goal.getY()) > .05
                || !allowed(level) || !level.getWorldBorder().isWithinBounds(goal)) return false;
        double direct = Math.hypot(goal.getX() + .5 - biter.getX(), goal.getZ() + .5 - biter.getZ());
        if (direct > BreachLane.MAX_LENGTH || direct < 1) return false;
        LivingEntity target = biter.getTarget();
        if (target != null && target.isAlive() && target.blockPosition().equals(goal)
                && biter.isWithinMeleeAttackRange(target) && biter.getSensing().hasLineOfSight(target)) return false;

        Field field = FIELDS.computeIfAbsent(level, key -> new Field());
        long now = level.getGameTime();
        field.begin(now);
        Actor actor = field.actors.computeIfAbsent(biter, key -> new Actor());
        UUID targetId = target == null ? null : target.getUUID();
        Intent intent = actor.intent;
        boolean sameGoal = intent != null && goal.equals(intent.goal()) && Objects.equals(targetId, intent.target());
        if (actor.called == now) return sameGoal && actor.working;
        actor.called = now;
        actor.working = false;
        if (!sameGoal) {
            actor.intent = intent = new Intent(goal.immutable(), targetId);
            actor.obstacle = null;
            actor.review = now;
        }
        if (actor.obstacle != null && BreachLane.stateIfLoaded(level, actor.obstacle.pos()) != actor.obstacle.state()) {
            actor.obstacle = null;
            actor.review = now;
        }
        if (now >= actor.review) {
            actor.review = now + 8 + (biter.getId() & 7);
            actor.obstacle = review(level, field, biter, intent.goal(), direct);
        }
        BreachLane.Obstacle obstacle = actor.obstacle;
        if (obstacle == null || field.checks >= WORK_LIMIT) return false;
        ++field.checks;
        BlockPos pos = obstacle.pos();
        Vec3 aim = BreachLane.hit(level, biter, pos);
        if (aim == null) {
            actor.obstacle = null;
            return false;
        }
        boolean swing = now >= actor.swing;
        if (swing && !mayDestroy(level, biter, pos, obstacle.state())) {
            actor.obstacle = null;
            return false;
        }
        Site wall = field.sites.get(pos);
        if (wall != null && (wall.state != obstacle.state() || now - wall.lastUse > 1)) {
            field.erase(level, pos, wall);
            wall = null;
        }
        if (wall == null) {
            if (field.sites.size() >= SITE_LIMIT) return false;
            wall = new Site(obstacle.state(), now);
            field.sites.put(pos, wall);
        }
        if (!wall.workers.admit(now, actor, intent)) return false;
        if (wall.lastUse != now) wall.votes = 0;
        int goalSwings = field.swings.getOrDefault(intent.goal(), 0);
        if (wall.votes >= VOTES_PER_BLOCK || goalSwings >= SWINGS_PER_GOAL) swing = false;
        wall.lastUse = now;
        actor.working = true;
        // Do not touch the target, queue tickets, goal selector or the melee attack cooldown.
        biter.getNavigation().stop();
        biter.getMoveControl().setWantedPosition(biter.getX(), biter.getY(), biter.getZ(), 0);
        biter.getLookControl().setLookAt(aim.x, aim.y, aim.z, 30, 30);
        if (!swing) return true;

        ++wall.votes;
        field.swings.put(intent.goal(), goalSwings + 1);
        actor.swing = now + SWING_TICKS;
        if (wall.work == null) wall.work = new BreachPolicy.Work(now, obstacle.hardness());
        if (wall.work.strike(now)) {
            // Honor the point-specific NeoForge veto, not the broad (FTB-aware) grief event.
            // Listeners may mutate blocks, targets or the rule, so validate again after posting.
            boolean destroyed = EventHooks.onEntityDestroyBlock(biter, pos, wall.state)
                    && allowed(level) && field.sites.get(pos) == wall && field.actors.get(biter) == actor
                    && biter.isAlive() && !biter.isRemoved() && mayDestroy(level, biter, pos, wall.state)
                    && BreachLane.hit(level, biter, pos) != null && BreachLane.stateIfLoaded(level, pos) == wall.state
                    && field.sites.get(pos) == wall && field.actors.get(biter) == actor
                    && level.destroyBlock(pos, Structures.drops(), biter);
            field.erase(level, pos, wall);
            actor.working = destroyed;
            actor.obstacle = null;
            actor.review = now + (destroyed ? 1 : 24);
            return destroyed;
        } else if (wall.stage != wall.work.stage()) {
            wall.stage = wall.work.stage();
            level.destroyBlockProgress(wall.id, pos, wall.stage);
        }
        return true;
    }

    /** Only the existing vanilla target's sight memory may be extended, not how it was acquired. */
    public static boolean holdingTarget(Biter biter, LivingEntity target) {
        if (!(biter.level() instanceof ServerLevel level)) return false;
        Field field = FIELDS.get(level);
        Actor actor = field == null ? null : field.actors.get(biter);
        return actor != null && actor.working && target != null && target.isAlive() && !target.isRemoved()
                && target.level() == level && actor.called == level.getGameTime() - 1
                && actor.intent != null && target.getUUID().equals(actor.intent.target())
                && target.blockPosition().equals(actor.intent.goal()) && allowed(level);
    }

    /** Invalidate even a target changed away and back before the next entity tick. */
    public static void targetChanged(Biter biter) {
        if (biter.level() instanceof ServerLevel level) {
            Field field = FIELDS.get(level);
            if (field != null) field.actors.remove(biter);
        }
    }

    private static boolean mayDestroy(ServerLevel level, PathfinderMob biter, BlockPos pos, BlockState state) {
        return BreachLane.stateIfLoaded(level, pos) == state && BreachLane.safe(level, pos, state)
                && state.canEntityDestroy(level, pos, biter);
    }

    private static boolean allowed(ServerLevel level) {
        return Structures.enabled() && level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING);
    }

    private static BreachLane.Obstacle review(ServerLevel level, Field field, PathfinderMob mob, BlockPos goal, double direct) {
        if (field.previews >= PREVIEW_LIMIT || field.reviews >= REVIEW_LIMIT) return null;
        ++field.previews;
        if (!BreachLane.nearObstacle(level, mob, goal)) return null;
        ++field.reviews;
        BreachLane.Obstacle obstacle = BreachLane.inspect(level, mob, goal);
        return obstacle != null && preferBreach(level, field, mob, goal, direct) ? obstacle : null;
    }

    private static boolean preferBreach(ServerLevel level, Field field, PathfinderMob mob, BlockPos goal, double direct) {
        Path current = mob.getNavigation().getPath();
        if (complete(current, goal) && !current.isDone() && !BreachPolicy.expensive(direct, length(mob, current))) return false;
        ProbeKey key = new ProbeKey(mob.getType(), mob.blockPosition(), goal);
        Probe probe = field.probes.get(key);
        if (probe == null || field.tick - probe.tick >= PROBE_TTL) {
            if (field.searches >= PROBE_LIMIT) return false; // no evidence: leave the vanilla chase alone
            ++field.searches;
            // Deliberately isolated: never changes/churns an existing PathNavigation or its queue.
            GroundPathNavigation local = new GroundPathNavigation(mob, level);
            local.setMaxVisitedNodesMultiplier(.75F);
            Path result = local.createPath(goal, 0);
            probe = new Probe(field.tick, complete(result, goal) ? length(mob, result) : Double.POSITIVE_INFINITY);
            if (field.probes.size() >= 128 && !field.probes.containsKey(key)) field.probes.pollFirstEntry();
            field.probes.put(key, probe);
        }
        return BreachPolicy.expensive(direct, probe.length);
    }

    private static boolean complete(Path path, BlockPos goal) {
        return path != null && path.canReach() && path.getNodeCount() > 0 && path.getTarget().equals(goal)
                && path.getNodePos(path.getNodeCount() - 1).equals(goal);
    }

    private static double length(PathfinderMob mob, Path path) {
        Vec3 previous = mob.position();
        double length = 0;
        for (int i = path.getNextNodeIndex(); i < path.getNodeCount(); ++i) {
            Vec3 next = path.getEntityPosAtNode(mob, i);
            length += previous.distanceTo(next);
            previous = next;
        }
        return length;
    }

    @SubscribeEvent
    public static void onServerPost(ServerTickEvent.Post event) {
        for (ServerLevel level : event.getServer().getAllLevels()) {
            Field field = FIELDS.get(level);
            if (field == null || field.sites.isEmpty()) continue;
            long now = level.getGameTime();
            boolean allowed = allowed(level);
            var sites = field.sites.entrySet().iterator();
            while (sites.hasNext()) {
                var entry = sites.next();
                Site site = entry.getValue();
                // A fixture may drive the public entry point later in this same Post event.
                if (!allowed || now - site.lastUse > 1 || BreachLane.stateIfLoaded(level, entry.getKey()) != site.state) {
                    level.destroyBlockProgress(site.id, entry.getKey(), -1);
                    sites.remove();
                }
            }
        }
    }

    @SubscribeEvent(receiveCanceled = true)
    public static void onNeighbors(BlockEvent.NeighborNotifyEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            Field field = FIELDS.get(level);
            Site site = field == null ? null : field.sites.get(event.getPos());
            if (site != null && BreachLane.stateIfLoaded(level, event.getPos()) != site.state) field.erase(level, event.getPos(), site);
        }
    }

    @SubscribeEvent(receiveCanceled = true)
    public static void onPlaced(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            Field field = FIELDS.get(level);
            Site site = field == null ? null : field.sites.get(event.getPos());
            if (site != null) field.erase(level, event.getPos(), site);
        }
    }

    private record Intent(BlockPos goal, UUID target) {}
    private record ProbeKey(EntityType<?> type, BlockPos origin, BlockPos goal) {}
    private record Probe(long tick, double length) {}

    private static final class Actor {
        Intent intent;
        long called = Long.MIN_VALUE, review, swing;
        boolean working;
        BreachLane.Obstacle obstacle;
    }

    private static final class Site {
        final int id = crackId++;
        final BlockState state;
        final BreachPolicy.Workers<Actor, Intent> workers = new BreachPolicy.Workers<>();
        BreachPolicy.Work work;
        long lastUse;
        int votes, stage = -1;

        Site(BlockState state, long now) {
            this.state = state;
            this.lastUse = now;
        }
    }

    private static final class Field {
        final Map<PathfinderMob, Actor> actors = new WeakHashMap<>();
        final Map<BlockPos, Site> sites = new HashMap<>();
        final Map<BlockPos, Integer> swings = new HashMap<>();
        final LinkedHashMap<ProbeKey, Probe> probes = new LinkedHashMap<>();
        long tick = Long.MIN_VALUE;
        int previews, reviews, searches, checks;

        void begin(long now) {
            if (tick == now) return;
            tick = now;
            previews = reviews = searches = checks = 0;
            swings.clear();
        }

        void erase(ServerLevel level, BlockPos pos, Site wall) {
            if (sites.remove(pos, wall)) level.destroyBlockProgress(wall.id, pos, -1);
        }
    }
}
