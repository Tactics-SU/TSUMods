package su.tactics.tsubiters.waves;

import java.util.Set;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import su.tactics.tsubiters.Biter;
import su.tactics.tsubiters.NavigationConfig;
import su.tactics.tsubiters.breach.Structures;

/** All terrain reads are bounded by the existing ticking window. No chunks requested by this adapter. */
final class WaveBreachWorld implements WaveBreach.Access<BlockState> {
    private final ServerLevel level;
    private final MarchWindow window;
    private final MarchWindow.View view;
    private final FlatTerrain terrain;
    private final Biter mob;
    private final BooleanSupplier owns;
    private final WaveBreachLane.Frame frame;
    private final Set<ResourceLocation> materials;
    private final boolean collective;

    WaveBreachWorld(ServerLevel level, MarchWindow window, MarchWindow.View view, FlatTerrain terrain, Biter mob,
                    BooleanSupplier owns, WaveBreachLane.Frame frame, Set<ResourceLocation> materials) {
        this(level, window, view, terrain, mob, owns, frame, materials, false);
    }

    WaveBreachWorld(ServerLevel level, MarchWindow window, MarchWindow.View view, FlatTerrain terrain, Biter mob,
                    BooleanSupplier owns, WaveBreachLane.Frame frame, Set<ResourceLocation> materials, boolean collective) {
        this.level = level; this.window = window; this.view = view; this.terrain = terrain; this.mob = mob;
        this.owns = owns; this.frame = frame; this.materials = materials; this.collective = collective;
    }

    @Override public WaveBreachLane.Frame frame() {
        return new WaveBreachLane.Frame(mob.position(), mob.getBbWidth() / 2.0, mob.getBbHeight(), frame.goal(), frame.xAxis(), frame.sign());
    }

    @Override public boolean inside(int x, int z) { return terrain.bounds.contains(x, z); }

    private LevelChunk loaded(BlockPos p) {
        var c = MarchWindow.chunk(p);
        if (!view.ready() || !level.getServer().isSameThread() || level.isOutsideBuildHeight(p)
                || !level.getWorldBorder().isWithinBounds(p) || !view.allowed().contains(c) || !window.ready(c)) return null;
        return level.getChunkSource().getChunkNow(c.x(), c.z());
    }

    @Override public BlockState state(BlockPos p) {
        var chunk = loaded(p);
        return chunk == null ? null : chunk.getBlockState(p);
    }

    @Override public WaveBreachLane.Cell cell(BlockPos p) {
        var chunk = loaded(p);
        if (chunk == null) return WaveBreachLane.Cell.UNKNOWN;
        var state = chunk.getBlockState(p);
        if (state.isAir()) return WaveBreachLane.Cell.AIR;
        return state.getFluidState().isEmpty() && state.isCollisionShapeFullBlock(chunk, p)
                ? WaveBreachLane.Cell.FULL : WaveBreachLane.Cell.OTHER;
    }

    @Override public boolean support(BlockPos p) {
        var chunk = loaded(p);
        if (chunk == null) return false;
        var s = chunk.getBlockState(p);
        return FlatTerrain.support(s) && Structures.safeWaveSupport(chunk, p, s);
    }

    @Override public String permission() { return permission(level, mob, owns, collective); }

    /** Entity and rule checks require no lane/chunk access, including during a shared window wait. */
    static String permission(ServerLevel level, Biter mob, BooleanSupplier owns) { return permission(level, mob, owns, false); }

    static String permission(ServerLevel level, Biter mob, BooleanSupplier owns, boolean collective) {
        if (!owns.getAsBoolean() || !mob.waveMarching() || mob.level() != level || !mob.isAlive() || mob.isRemoved()
                || !mob.onGround() || mob.isInLiquid() || mob.isPassenger()) return "ORDER_OR_MEMBER_CHANGED";
        if (!(collective ? NavigationConfig.waveGroupBreachEnabled() : NavigationConfig.waveBreachEnabled()) || !Structures.enabled())
            return "CONFIG_DISABLED";
        return level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING) ? null : "MOB_GRIEFING";
    }

    @Override public float hardness(BlockPos p, BlockState expected) {
        var chunk = loaded(p);
        return chunk == null ? -1 : expected.getDestroySpeed(chunk, p);
    }

    @Override public boolean material(BlockPos p, BlockState expected) {
        var chunk = loaded(p);
        if (chunk == null || chunk.getBlockState(p) != expected || !matches(expected)
                || !Structures.safeWaveCube(chunk, p, expected) || hardness(p, expected) > 3) return false;
        // Never strip supports from attached items, falling blocks, cables, fluids or block entities.
        for (Direction side : Direction.values()) {
            var q = p.relative(side);
            var adjacent = loaded(q);
            if (adjacent == null) return false;
            var s = adjacent.getBlockState(q);
            if (s.isAir() || side == Direction.DOWN && FlatTerrain.support(s) && Structures.safeWaveSupport(adjacent, q, s)) continue;
            if (!matches(s) || !Structures.safeWaveCube(adjacent, q, s)) return false;
        }
        return true;
    }

    private boolean matches(BlockState s) { return materials.contains(BuiltInRegistries.BLOCK.getKey(s.getBlock())); }

    @Override public boolean contact(BlockPos p) {
        var b = mob.getBoundingBox();
        double x = gap(b.minX, b.maxX, p.getX()), y = gap(b.minY, b.maxY, p.getY()), z = gap(b.minZ, b.maxZ, p.getZ());
        var block = new AABB(p);
        if (b.intersects(block) || x * x + y * y + z * z > .85 * .85) return false;
        // Real vanilla ray geometry on a guarded BlockGetter; unreadable cells are opaque.
        var hit = clipped.clip(new ClipContext(mob.getEyePosition(), Vec3.atCenterOf(p), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, mob));
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(p);
    }

    private static double gap(double min, double max, int cell) { return Math.max(0, Math.max(min - cell - 1, cell - max)); }

    private final BlockGetter clipped = new BlockGetter() {
        @Override public BlockState getBlockState(BlockPos p) {
            BlockState s = state(p);
            return s == null ? Blocks.BEDROCK.defaultBlockState() : s;
        }
        @Override public FluidState getFluidState(BlockPos p) { return getBlockState(p).getFluidState(); }
        @Override public BlockEntity getBlockEntity(BlockPos p) { return null; }
        @Override public int getHeight() { return level.getHeight(); }
        @Override public int getMinBuildHeight() { return level.getMinBuildHeight(); }
    };

    @Override public boolean canDestroy(BlockPos p, BlockState expected) {
        return expected.canEntityDestroy(level, p, mob) && level.getEntities(mob, new AABB(p).inflate(0, .05, 0), e -> true).isEmpty();
    }

    @Override public boolean hook(BlockPos p, BlockState expected) { return EventHooks.onEntityDestroyBlock(mob, p, expected); }
    @Override public boolean remove(BlockPos p) { return level.destroyBlock(p, Structures.drops(), mob); }
    @Override public void strike(BlockPos p, int stage) {
        var aim = Vec3.atCenterOf(p);
        mob.getLookControl().setLookAt(aim.x, aim.y, aim.z, 30, 30);
        mob.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        level.destroyBlockProgress(mob.getId(), p, stage);
    }
    @Override public void clear(BlockPos p) { level.destroyBlockProgress(mob.getId(), p, -1); }
}
