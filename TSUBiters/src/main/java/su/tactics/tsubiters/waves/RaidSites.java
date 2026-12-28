package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.EventHooks;
import su.tactics.tsubiters.Biter;
import su.tactics.tsubiters.NavigationConfig;
import su.tactics.tsubiters.breach.Structures;

/** Explicit machine targets; discovered walls are local work on an active, commissioned assault. */
public final class RaidSites {
    private final RaidTargets targets = NavigationConfig.raidTargets();
    private static final int MAX_MACHINES = 8, MAX_OBSTACLES = 32;
    private static final double OBSTACLE_RANGE = 4;
    private static final int MAX_DISCOVERED = 128, MAX_PASSAGE_BLOCKS = 32;
    private static final double PASSAGE_RANGE = 12, LOCAL_RANGE = 3.5;

    /** Posted on the server thread once on first deployment; offers are accepted only during the post. */
    public static final class Query extends Event {
        private final RaidSites sites;
        private final Thread owner = Thread.currentThread();
        private boolean closed, failed, committed;

        private Query(RaidSites sites) { this.sites = sites; }
        public ServerLevel level() { return sites.level; }
        public UUID series() { return sites.series; }
        public Vec3 area() { return sites.area; }
        public boolean accepts(ResourceLocation type) { return sites.targets.accepts(type); }
        public boolean machine(BlockPos pos, int priority) { return machine(pos, priority, sites.targets.defaultHp()); }
        public boolean machine(BlockPos pos, int priority, int hp) { return offer(pos, priority, hp, false); }
        public boolean obstacle(BlockPos pos, int hp) { return offer(pos, 0, hp, true); }

        private boolean offer(BlockPos pos, int priority, int hp, boolean obstacle) {
            if (Thread.currentThread() != owner || closed || failed || committed) return false;
            if ((!obstacle && priority < 1) || !sites.register(pos, priority, hp, obstacle)) failed = true;
            return !failed;
        }

        /** A failed offer or interrupted observer must not authorize work. A machine-only set opts in to
         * physical obstacle discovery; explicitly listed obstacles retain the legacy arena rules. */
        public boolean commit(int machines, int obstacles) {
            if (Thread.currentThread() != owner || closed || failed || committed) return false;
            committed = machines > 0 && sites.offeredMachines.size() == machines
                    && sites.sites.size() - machines == obstacles;
            failed = !committed;
            return committed;
        }
    }

    /** Observation after a committed hit, not a permission or a cancellable event. */
    public static final class Strike extends Event {
        private final Biter actor;
        private final BlockPos pos;
        private final boolean destroyed, obstacle;

        private Strike(Biter actor, Site site) {
            this.actor = actor;
            this.pos = site.pos;
            this.destroyed = site.destroyed();
            this.obstacle = site.obstacle;
        }

        public Biter actor() { return actor; }
        public BlockPos pos() { return pos; }
        public boolean destroyed() { return destroyed; }
        public boolean obstacle() { return obstacle; }
    }

    static final class Site {
        private final UUID id = UUID.randomUUID();
        private final BlockPos pos;
        private final int priority;
        private final boolean obstacle, discovered;
        private final RaidSiteHit hit;

        private Site(BlockPos pos, int priority, boolean obstacle, boolean discovered, BlockState state, BlockEntity entity, int hp) {
            this.pos = pos;
            this.priority = priority;
            this.obstacle = obstacle;
            this.discovered = discovered;
            this.hit = new RaidSiteHit(identity(state, entity), entity, hp);
        }

        private Object identity(BlockState state, BlockEntity entity) {
            // No instance identity for a plain block; at least reject state changes. A BE can
            // change properties while remaining the same live instance (e.g. a lit machine).
            return discovered && entity == null ? state : state.getBlock();
        }

        UUID id() { return id; }
        BlockPos pos() { return pos; }
        int priority() { return priority; }
        boolean destroyed() { return hit.destroyed(); }
        boolean retired() { return hit.retired(); }
        boolean obstacle() { return obstacle; }
        boolean discovered() { return discovered; }
    }

    private final ServerLevel level;
    private final UUID series;
    private final Vec3 area;
    private final Predicate<Biter> sameSeries;
    private final Map<BlockPos, Site> sites = new HashMap<>();
    // No eviction/reset of HP or tombstones in a raid. Full ledger fails closed; only a
    // reachable front cell can enter it, never the rest of the speculative passage.
    private final Map<BlockPos, Site> discovered = new HashMap<>();
    private final List<Site> offeredMachines = new ArrayList<>();
    private List<Site> machines = List.of();
    private RaidBreachCost discoveryCost;
    private boolean opened;

    RaidSites(ServerLevel level, UUID series, Vec3 area, Predicate<Biter> sameSeries) {
        this.level = level;
        this.series = series;
        this.area = area;
        this.sameSeries = sameSeries;
    }

    void open() {
        if (!serverThread() || opened) return;
        opened = true;
        var query = new Query(this);
        try {
            NeoForge.EVENT_BUS.post(query);
            if (query.committed) {
                machines = List.copyOf(offeredMachines);
                // Explicit legacy arenas keep their original, closed obstacle set.
                if (!machines.isEmpty() && sites.size() == machines.size()) discoveryCost = NavigationConfig.raidBreachCost();
            }
        } finally {
            query.closed = true;
        }
    }

    List<Site> machines() { return machines; }

    private boolean register(BlockPos p, int priority, int hp, boolean obstacle) {
        if (p == null || hp < 1 || hp > RaidTargets.MAX_HP || !targets.inRange(area.distanceToSqr(Vec3.atCenterOf(p)))
                || sites.containsKey(p) || (obstacle ? sites.size() - offeredMachines.size() >= MAX_OBSTACLES : offeredMachines.size() >= MAX_MACHINES)
                || !allowedWorld(level.getChunkSource().getGenerator() instanceof FlatLevelSource,
                        level == level.getServer().overworld(), obstacle)) return false;
        LevelChunk chunk = ticking(p);
        if (chunk == null) return false;
        BlockState state = chunk.getBlockState(p);
        BlockEntity be = chunk.getBlockEntities().get(p); // Don't create or unpack a pending BE.
        boolean allowed = obstacle ? brick(chunk, p, state)
                : targets.accepts(BuiltInRegistries.BLOCK.getKey(state.getBlock())) && machine(p, state, be);
        if (!allowed) return false;
        BlockPos pos = p.immutable();
        var site = new Site(pos, priority, obstacle, false, state, be, hp);
        sites.put(pos, site);
        if (!obstacle) offeredMachines.add(site);
        return true;
    }

    // The explicit brick list belongs to legacy flat arenas. Elsewhere only an
    // explicitly commissioned Overworld machine can initiate physical discovery.
    static boolean allowedWorld(boolean flat, boolean overworld, boolean obstacle) {
        return flat || (overworld && !obstacle);
    }

    boolean available(Site s) { return original(s) != null; }

    private boolean known(Site s) {
        return s != null && (s.discovered ? discovered : sites).get(s.pos) == s;
    }

    private BlockState original(Site s) {
        if (!serverThread() || !known(s) || s.hit.retired()) return null;
        var c = ticking(s.pos);
        if (c == null) return null;
        var state = c.getBlockState(s.pos);
        var be = c.getBlockEntities().get(s.pos);
        if (!s.hit.matches(s.identity(state, be), be)) return null;
        if (s.discovered) return material(s.pos, c) == null ? null : state;
        return (s.obstacle ? brick(c, s.pos, state) : machine(s.pos, state, be)) ? state : null;
    }

    private boolean machine(BlockPos p, BlockState state, BlockEntity be) {
        return state.getFluidState().isEmpty() && liveEntity(p, state, be);
    }

    private boolean liveEntity(BlockPos p, BlockState state, BlockEntity be) {
        return state.hasBlockEntity() && be != null && !be.isRemoved()
                && be.getLevel() == level && be.getBlockPos().equals(p) && be.getType().isValid(state);
    }

    private static boolean brick(LevelChunk c, BlockPos p, BlockState state) {
        return state.is(Blocks.BRICKS) && Structures.safeWaveCube(c, p, state);
    }

    boolean contact(Biter b, Site s) {
        return b != null && s != null && !s.discovered && RaidAssault.reaches(b.getBoundingBox(), s.pos) && actor(b) && available(s) && rules()
                && s.pos.equals(firstBlock(b, s.pos)) && safeNeighbors(s.pos) && unprotected(b, s.pos);
    }

    private boolean unprotected(Biter b, BlockPos p) {
        var support = new AABB(p).expandTowards(0, .05, 0);
        if (support.intersects(b.getBoundingBox()) && RaidAssault.protectsSupport(sameSeries.test(b), b.getY(), p.getY()))
            return false;
        return level.getEntities(b, support, e -> !(e instanceof ItemEntity) && RaidAssault.protectsSupport(
                e instanceof Biter ally && sameSeries.test(ally), e.getY(), p.getY())).isEmpty();
    }

    Site blocking(Biter b, Site goal) {
        if (!actor(b) || !rules() || goal == null || goal.obstacle || !available(goal)) return null;
        var first = firstBlock(b, goal.pos);
        if (first == null) return null;
        if (first.equals(goal.pos)) {
            // SMALL's eyes are only .375 high, but its body is 1.03125 high. An eye ray
            // through a lower opening is not proof of headroom. Never adopt an unrelated roof.
            double y = b.getBoundingBox().maxY - 1.e-5;
            if (goal.pos.getY() != b.blockPosition().getY() || y <= goal.pos.getY() + 1) return null;
            var from = new Vec3(b.getX(), y, b.getZ());
            var to = new Vec3(goal.pos.getX() + .5, y, goal.pos.getZ() + .5);
            first = firstBlock(b, from, to);
            if (first == null || first.getY() != goal.pos.getY() + 1) return null;
            var below = sites.get(first.below());
            if (below == null || !below.obstacle || !below.destroyed()) return null;
            var c = ticking(below.pos);
            if (c == null || !c.getBlockState(below.pos).isAir()) return null;
        }
        var s = sites.get(first);
        return s != null && s.obstacle && available(s) && safeNeighbors(s.pos) ? s : null;
    }

    record Lane(Site goal, Direction exit, BlockPos cut) {
        Lane(Site goal, Direction exit) { this(goal, exit, null); }
    }

    /** Conservative lattice for the shared search. Non-cubes are neither air nor
     * permission to dig. Keep the existing detailed shape test for local contacts. */
    // Leave room for mandatory work even if several machines share this ledger.
    boolean roomForExtras() { return discovered.size() < MAX_DISCOVERED / 2; }

    int depthCost(BlockPos p) {
        var c = ticking(p);
        if (c == null || discoveryCost == null) return -2;
        var state = c.getBlockState(p);
        if (state.isAir()) return 0;
        var view = new RayView();
        if (!state.getFluidState().isEmpty() || !state.isCollisionShapeFullBlock(view, p) || view.missing) return -2;
        int bites = remainingBites(p);
        return bites > 0 ? bites : -1;
    }

    boolean depthStep(Biter b, Vec3 delta) {
        if (!actor(b) || delta.lengthSqr() > 1.01 || delta.y != 0) return false;
        var view = new RayView();
        return collision(view, CollisionContext.of(b), b.getBoundingBox().deflate(RaidPassage.EPS).expandTowards(delta)) == null && !view.missing;
    }
    record Barrier(BlockPos pos, double entry, boolean reaches, List<AABB> shapes) {}
    record Passage(Lane lane, Vec3 delta, List<Barrier> blocks) {
        Barrier front() { return blocks.isEmpty() ? null : blocks.getFirst(); }

        Vec3 clearPrefix() {
            var front = front();
            double len = delta.length();
            return front == null || len == 0 ? Vec3.ZERO : delta.scale(Math.max(0, front.entry - .08 / len));
        }
    }
    private record Material(BlockState state, BlockEntity entity, int hp) {}
    record Witness(BlockPos pos, BlockState state, BlockEntity entity) {}

    Site discoveryGoal() {
        if (discoveryCost != null) for (var goal : machines) if (available(goal)) return goal;
        return null;
    }

    Lane lane(Site goal) {
        return discoveryCost != null && goal != null && machines.contains(goal) ? new Lane(goal, null) : null;
    }

    Passage passage(Biter b, Lane lane) { return passage(b, lane, PASSAGE_RANGE); }
    Passage localPassage(Biter b, Lane lane) { return passage(b, lane, LOCAL_RANGE); }

    private Passage passage(Biter b, Lane lane, double limit) {
        if (lane == null || lane(lane.goal) == null || !actor(b) || !rules() || !available(lane.goal)) return null;
        AABB body = b.getBoundingBox();
        if (!(body.getXsize() > 2 * RaidPassage.EPS && body.getXsize() <= 4 && body.getZsize() > 2 * RaidPassage.EPS
                && body.getZsize() <= 4 && body.getYsize() > 2 * RaidPassage.EPS && body.getYsize() <= 4)) return null;
        Vec3 delta;
        if (lane.cut != null) {
            // Only a reachable exposed face of the current excavation step, never a remote bite.
            delta = Vec3.atCenterOf(lane.cut).subtract(b.position().add(0, body.getYsize() / 2, 0));
            if (delta.lengthSqr() > limit*limit || !RaidPassage.reaches(body, new AABB(lane.cut))
                    || !lane.cut.equals(firstBlock(b, lane.cut))) return null;
        } else if (lane.exit != null) delta = RaidAssault.edgeSpan(body, lane.exit).delta();
        else {
            var goal = lane.goal.pos;
            // Horizontal, same-level work only; a support below the feet is never part of this sweep.
            if (Math.abs(b.getY() - goal.getY()) > .60) return null;
            var full = new Vec3(goal.getX() + .5 - b.getX(), 0, goal.getZ() + .5 - b.getZ());
            double len = full.length();
            if (!Double.isFinite(len) || len <= RaidPassage.EPS || len > PASSAGE_RANGE) return null;
            double entry = new RaidPassage(body, full).entry(new AABB(goal));
            if (!Double.isFinite(entry)) return null;
            delta = full.scale(Math.min(limit / len, Math.max(0, entry - RaidPassage.EPS / len)));
        }
        var sweep = new RaidPassage(body, delta);
        var box = sweep.bounds();
        var view = new RayView();
        var context = CollisionContext.of(b);
        var p = new BlockPos.MutableBlockPos();
        var hits = new ArrayList<Barrier>();
        for (int x = Mth.floor(box.minX) - 1; x <= Mth.floor(box.maxX) + 1; ++x)
            for (int z = Mth.floor(box.minZ) - 1; z <= Mth.floor(box.maxZ) + 1; ++z)
                for (int y = Mth.floor(box.minY) - 1; y <= Mth.floor(box.maxY) + 1; ++y) {
                    p.set(x, y, z);
                    BlockState state = view.getBlockState(p);
                    if (view.missing) return null;
                    if (state.isAir()) continue;
                    var aabbs = state.getCollisionShape(view, p, context).toAabbs();
                    if (view.missing) return null;
                    double entry = Double.POSITIVE_INFINITY;
                    boolean reaches = false, embedded = false;
                    for (var raw : aabbs) {
                        AABB shape = raw.move(x, y, z);
                        embedded |= shape.intersects(sweep.body());
                        double at = sweep.entry(shape);
                        if (!Double.isFinite(at)) continue;
                        entry = Math.min(entry, at);
                        reaches |= RaidPassage.reaches(body, shape);
                    }
                    if (!Double.isFinite(entry)) continue;
                    if (hits.size() == MAX_PASSAGE_BLOCKS) return null;
                    var shapes = new ArrayList<AABB>(aabbs.size());
                    for (var raw : aabbs) shapes.add(raw.move(x, y, z));
                    hits.add(new Barrier(p.immutable(), entry, reaches && !embedded, List.copyOf(shapes)));
                }
        hits.sort(Comparator.comparingDouble(Barrier::entry).thenComparing(Barrier::pos));
        return new Passage(lane, delta, List.copyOf(hits));
    }

    private Material material(BlockPos p, LevelChunk c) {
        var state = c.getBlockState(p);
        if (state.isAir() || state.getBlock() instanceof LiquidBlock) return null;
        var be = c.getBlockEntities().get(p);
        if (state.hasBlockEntity() ? !liveEntity(p, state, be) : be != null || c.getBlockEntityNbt(p) != null) return null;
        var view = new RayView();
        int hp = discoveryCost.hp(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(), state.getDestroySpeed(view, p));
        return hp > 0 && !view.missing ? new Material(state, be, hp) : null;
    }

    private Material candidate(BlockPos p) {
        if (sites.containsKey(p) || !targets.inRange(area.distanceToSqr(Vec3.atCenterOf(p)))) return null;
        var c = ticking(p);
        return c == null ? null : material(p, c);
    }

    Site discovered(BlockPos pos) { return discovered.get(pos); }

    Witness witness(BlockPos pos) {
        var hit = discovered.get(pos);
        if (hit != null ? !available(hit) : discovered.size() >= MAX_DISCOVERED) return null;
        var m = candidate(pos);
        return m == null ? null : new Witness(pos, m.state, m.entity);
    }

    boolean unchanged(Witness witness) {
        var c = ticking(witness.pos);
        return c != null && c.getBlockState(witness.pos) == witness.state
                && c.getBlockEntities().get(witness.pos) == witness.entity;
    }

    /** Read cost further down the passage, without allocating an identity or authorizing a strike. */
    int remainingBites(BlockPos p) {
        var s = discovered.get(p);
        if (s != null) return original(s) == null ? 0 : s.hit.remainingBites();
        var m = candidate(p);
        return m == null ? 0 : m.hp / RaidSiteHit.DAMAGE;
    }

    boolean atFront(Biter b, Passage p) { return p != null && p.front() != null && atFront(b, p, p.front().pos); }

    Site adopt(Biter b, Passage p) {
        if (!atFront(b, p)) return null;
        var pos = p.front().pos;
        var existing = discovered.get(pos);
        if (existing != null) return available(existing) ? existing : null;
        if (discovered.size() >= MAX_DISCOVERED) return null;
        var m = candidate(pos);
        if (m == null) return null;
        var site = new Site(pos, 0, true, true, m.state, m.entity, m.hp);
        discovered.put(pos, site);
        return site;
    }

    boolean contact(Biter b, Site s, Lane lane) {
        return s != null && s.discovered && available(s) && atFront(b, localPassage(b, lane), s.pos);
    }

    private boolean atFront(Biter b, Passage p, BlockPos pos) {
        var front = p == null ? null : p.front();
        if (front == null || !front.pos.equals(pos) || !front.reaches
                || p.lane.cut != null && !p.lane.cut.equals(pos)) return false;
        if (p.lane.exit != null) {
            // Another worker or a callback may have opened a different exit during the windup.
            for (var d : Direction.Plane.HORIZONTAL) if (d != p.lane.exit) {
                var alternative = localPassage(b, new Lane(p.lane.goal, d));
                if (alternative == null || alternative.front() == null) return false;
            }
        }
        // Connected walls and fluids are fine. Native removal can update neighbours, so
        // check that all those cells are readable, but don't turn them into targets.
        for (Direction d : Direction.values()) if (loaded(pos.relative(d)) == null) return false;
        for (AABB shape : front.shapes) {
            AABB support = shape.expandTowards(0, .05, 0);
            if (support.intersects(b.getBoundingBox()) && b.getY() < shape.maxY - RaidPassage.EPS) return false;
            if (!level.getEntities(b, support, e -> !(e instanceof ItemEntity) && (
                    !(e instanceof Biter ally) || !sameSeries.test(ally) || e.getY() < shape.maxY - RaidPassage.EPS)).isEmpty()) return false;
        }
        return true;
    }

    record Escape(Direction edge, Site block) {}

    /** Local only: check a horizontal body span and whether its end still has support.
     * No search below the lip, landing check or alteration of gravity. */
    Escape escape(Biter b, Vec3 focus, boolean elevated, boolean mayBreach) {
        if (!actor(b) || (!elevated && !mayBreach)) return null;
        double dx = focus.x - b.getX(), dz = focus.z - b.getZ();
        Direction x = dx >= 0 ? Direction.EAST : Direction.WEST;
        Direction z = dz >= 0 ? Direction.SOUTH : Direction.NORTH;
        Direction first = Math.abs(dx) >= Math.abs(dz) ? x : z;
        Direction side = first == x ? z : x;
        Direction[] tries = {first, side, side.getOpposite(), first.getOpposite()};
        var view = new RayView();
        var context = CollisionContext.of(b);
        Site obstacle = null;
        for (Direction d : tries) {
            var step = RaidAssault.edgeSpan(b.getBoundingBox(), d);
            BlockPos wall = collision(view, context, step.body());
            if (view.missing) return null;
            if (wall != null) {
                var s = sites.get(wall);
                if (mayBreach && obstacle == null && s != null && s.obstacle && contact(b, s)) obstacle = s;
            } else if (elevated && ticking(BlockPos.containing(b.position().add(step.delta()))) != null) {
                if (collision(view, context, step.lip()) == null && !view.missing) return new Escape(d, null);
                if (view.missing) return null;
            }
            // On the ground only the obstruction in the preferred direction is relevant.
            if (!elevated) break;
        }
        return obstacle == null ? null : new Escape(null, obstacle);
    }

    private static BlockPos collision(RayView view, CollisionContext context, AABB box) {
        var p = new BlockPos.MutableBlockPos();
        BlockPos first = null;
        // Padding covers adjacent collision shapes and preflights the lip's loaded columns.
        for (int x = Mth.floor(box.minX) - 1; x <= Mth.floor(box.maxX) + 1; ++x)
            for (int z = Mth.floor(box.minZ) - 1; z <= Mth.floor(box.maxZ) + 1; ++z)
                for (int y = Mth.floor(box.minY) - 1; y <= Mth.floor(box.maxY) + 1; ++y) {
                    p.set(x, y, z);
                    var state = view.getBlockState(p);
                    if (view.missing) return null;
                    if (first != null || state.isAir()) continue;
                    for (var shape : state.getCollisionShape(view, p, context).toAabbs())
                        if (shape.move(x, y, z).intersects(box)) { first = p.immutable(); break; }
                    if (view.missing) return null;
                }
        return first;
    }

    boolean strike(Biter b, Site s, BooleanSupplier owns, Lane lane) {
        if (!serverThread() || !known(s)) return false;
        boolean committed = s.hit.strike(new RaidSiteHit.Access<BlockState>() {
            @Override public BlockState inspect() {
                if (!actor(b) || !owns.getAsBoolean() || !rules() || !actor(b)) return null;
                BlockState state = original(s);
                if (state == null) return null;
                if (s.discovered) {
                    var passage = localPassage(b, lane);
                    return atFront(b, passage, s.pos) && owns.getAsBoolean() && original(s) == state ? state : null;
                }
                return RaidAssault.reaches(b.getBoundingBox(), s.pos) && safeNeighbors(s.pos)
                        && s.pos.equals(firstBlock(b, s.pos)) && unprotected(b, s.pos) ? state : null;
            }
            @Override public boolean canDestroy(BlockState state) { return state.canEntityDestroy(level, s.pos, b); }
            @Override public boolean beforeRemove(BlockState state) { return EventHooks.onEntityDestroyBlock(b, s.pos, state); }
            @Override public boolean removeConfirmed() {
                if (!level.destroyBlock(s.pos, Structures.drops(), b)) return false;
                // A missing chunk or another block put back by synchronous callbacks is not proof of an opening.
                var c = loaded(s.pos);
                if (c == null) return false;
                var after = c.getBlockState(s.pos);
                return (after.isAir() || s.discovered && after.getBlock() instanceof LiquidBlock)
                        && !c.getBlockEntities().containsKey(s.pos) && c.getBlockEntityNbt(s.pos) == null;
            }
        });
        // The pinned NeoForge bus has no hasListeners method.
        if (committed) NeoForge.EVENT_BUS.post(new Strike(b, s));
        return committed;
    }

    private boolean safeNeighbors(BlockPos pos) {
        if (discoveryCost != null) {
            for (var side : Direction.values()) if (loaded(pos.relative(side)) == null) return false;
            return true; // Adjacent masonry does not make an explicitly targeted machine invulnerable.
        }
        // Inspect only the six neighbours of the proposed removal, never adopt new targets.
        // A listed brick can abut other listed ordinary bricks (including a second row), but
        // never tear off attached blocks, pipes, fluids or BEs.
        for (Direction side : Direction.values()) {
            BlockPos p = pos.relative(side);
            LevelChunk c = loaded(p);
            if (c == null) return false;
            var state = c.getBlockState(p);
            if (state.isAir() && !state.hasBlockEntity() && state.getFluidState().isEmpty()
                    && !c.getBlockEntities().containsKey(p) && c.getBlockEntityNbt(p) == null) continue;
            if (side == Direction.DOWN && FlatTerrain.support(state) && Structures.safeWaveSupport(c, p, state)) continue;
            Site neighbor = sites.get(p);
            if (neighbor == null || !neighbor.obstacle || original(neighbor) == null) return false;
        }
        return true;
    }

    private boolean actor(Biter b) {
        // waveRaid is enabled only on the DEPLOY handoff and remains enabled in RAID.
        return serverThread() && b != null && b.level() == level && b.waveRaid() && sameSeries.test(b) && b.getTarget() == null
                && b.isAlive() && !b.isRemoved() && !b.isNoAi() && b.onGround() && !b.isInLiquid() && !b.isPassenger()
                && ticking(b.blockPosition()) != null;
    }

    private boolean rules() { return Structures.enabled() && level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING); }
    private boolean serverThread() { return level.getServer().isSameThread(); }

    private boolean readable(BlockPos p) {
        return serverThread() && !level.isOutsideBuildHeight(p) && level.getWorldBorder().isWithinBounds(p);
    }

    private LevelChunk loaded(BlockPos p) {
        return readable(p) ? loadedChunk(p.getX() >> 4, p.getZ() >> 4) : null;
    }

    private LevelChunk loadedChunk(int x, int z) {
        var c = level.getChunkSource().getChunkNow(x, z);
        return c != null && c.getFullStatus().isOrAfter(FullChunkStatus.FULL) ? c : null;
    }

    private LevelChunk ticking(BlockPos p) {
        var c = loaded(p);
        return c != null && level.isPositionEntityTicking(p) ? c : null;
    }

    /** Nearest real collision face; no clip against the live Level and no reads of unknown chunks. */
    private BlockPos firstBlock(Biter b, BlockPos target) {
        return firstBlock(b, b.getEyePosition(), Vec3.atCenterOf(target));
    }

    private BlockPos firstBlock(Biter b, Vec3 from, Vec3 destination) {
        Vec3 direction = destination.subtract(from);
        double length = direction.length();
        if (!Double.isFinite(length) || length < 1.0e-6) return null;
        // Bound the wall probe by the distance to the obstruction, not to the machine behind it.
        Vec3 to = from.add(direction.scale(Math.min(1, OBSTACLE_RANGE / length)));
        var view = new RayView();
        var context = CollisionContext.of(b);
        BlockHitResult first = null;
        double nearest = Double.POSITIVE_INFINITY;
        boolean tied = false;
        // The short segment plus one cell on each side accounts for large collision shapes
        // (e.g. the upper part of fences), even when their own cell is not on the ray.
        var pos = new BlockPos.MutableBlockPos();
        for (int x = min(from.x, to.x) - 1; x <= max(from.x, to.x) + 1; ++x) {
            for (int z = min(from.z, to.z) - 1; z <= max(from.z, to.z) + 1; ++z) {
                for (int y = min(from.y, to.y) - 1; y <= max(from.y, to.y) + 1; ++y) {
                    pos.set(x, y, z);
                    var state = view.getBlockState(pos);
                    if (view.missing) return null;
                    if (state.isAir()) continue;
                    var hit = state.getCollisionShape(view, pos, context).clip(from, to, pos.immutable());
                    if (view.missing) return null;
                    if (hit == null) continue;
                    double d = from.distanceToSqr(hit.getLocation());
                    if (d < nearest - 1.0e-9) {
                        first = hit;
                        nearest = d;
                        tied = false;
                    } else if (Math.abs(d - nearest) <= 1.0e-9) tied = true;
                }
            }
        }
        return first == null || first.isInside() || tied ? null : first.getBlockPos();
    }

    private static int min(double a, double b) { return Mth.floor(Math.min(a, b)); }
    private static int max(double a, double b) { return Mth.floor(Math.max(a, b)); }

    private final class RayView implements BlockGetter {
        private boolean missing;
        private LevelChunk last;
        private int lastX, lastZ;

        private LevelChunk chunk(BlockPos p) {
            if (readable(p)) {
                int x = p.getX() >> 4, z = p.getZ() >> 4;
                if (last == null || lastX != x || lastZ != z) {
                    last = loadedChunk(x, z);
                    lastX = x;
                    lastZ = z;
                }
                if (last != null) return last;
            }
            missing = true;
            return null;
        }

        @Override public BlockState getBlockState(BlockPos p) {
            var c = chunk(p);
            return c == null ? Blocks.BEDROCK.defaultBlockState() : c.getBlockState(p);
        }
        @Override public FluidState getFluidState(BlockPos p) { return getBlockState(p).getFluidState(); }
        @Override public BlockEntity getBlockEntity(BlockPos p) {
            var c = chunk(p);
            if (c == null) return null;
            var be = c.getBlockEntities().get(p);
            if ((be == null || be.isRemoved()) && c.getBlockState(p).hasBlockEntity()) missing = true;
            return be;
        }
        @Override public int getHeight() { return level.getHeight(); }
        @Override public int getMinBuildHeight() { return level.getMinBuildHeight(); }
    }
}
