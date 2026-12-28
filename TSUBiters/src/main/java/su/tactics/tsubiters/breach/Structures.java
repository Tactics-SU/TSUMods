package su.tactics.tsubiters.breach;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TintedGlassBlock;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import su.tactics.tsubiters.NavigationConfig;

/** Server-only classification, independent of geometry, mob permissions and destruction. */
public final class Structures {
    private static volatile Materials normal = new Materials(List.of(), Set.of(), List.of());
    private static volatile Materials inClaim = normal;

    private Structures() {}

    public static void register() {
        StructureTracking.register();
    }

    public static boolean enabled() {
        return NavigationConfig.breakBlockingStructures();
    }

    public static boolean drops() {
        return NavigationConfig.dropBrokenBlocks();
    }

    public static boolean eligible(ServerLevel level, BlockPos pos) {
        if (!enabled()) return false;
        LevelChunk chunk = loadedChunk(level, pos);
        if (chunk == null) return false;
        BlockState state = chunk.getBlockState(pos);
        if (!safe(chunk, pos, state)) return false;
        if (StructureTracking.recorded(chunk, pos, state)) return true;

        var entries = NavigationConfig.structureBlocks();
        var ordinary = normal;
        if (ordinary.source() != entries) normal = ordinary = Materials.parse(entries);
        if (ordinary.contains(state)) return true;

        entries = NavigationConfig.claimStructureBlocks();
        var additional = inClaim;
        if (additional.source() != entries) inClaim = additional = Materials.parse(entries);
        return additional.contains(state) && claimed(level, pos);
    }

    public static boolean claimed(ServerLevel level, BlockPos pos) {
        return level.getServer().isSameThread() && StructureClaims.claimed(level, pos);
    }

    static LevelChunk loadedChunk(ServerLevel level, BlockPos pos) {
        if (!level.getServer().isSameThread() || level.isOutsideBuildHeight(pos)) return null;
        return level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(pos.getX()),
                SectionPos.blockToSectionCoord(pos.getZ()));
    }

    static boolean safe(LevelChunk chunk, BlockPos pos, BlockState state) {
        return safeState(chunk, pos, state)
                && !chunk.getBlockEntities().containsKey(pos) && chunk.getBlockEntityNbt(pos) == null;
    }

    /** Support only: caller has checked its explicit floor whitelist, not its destructibility. */
    public static boolean safeWaveSupport(LevelChunk chunk, BlockPos pos, BlockState state) {
        return !state.hasBlockEntity() && state.getFluidState().isEmpty() && state.isCollisionShapeFullBlock(chunk, pos)
                && !chunk.getBlockEntities().containsKey(pos) && chunk.getBlockEntityNbt(pos) == null;
    }

    /** Reuse the safety check, not combat’s placement/claim material authorization. */
    public static boolean safeWaveCube(LevelChunk chunk, BlockPos pos, BlockState state) {
        return safe(chunk, pos, state) && state.isCollisionShapeFullBlock(chunk, pos);
    }

    static boolean safeState(BlockGetter blocks, BlockPos pos, BlockState state) {
        if (!simple(state.getBlock()) || state.isAir() || state.canBeReplaced() || state.hasBlockEntity()
                || !state.getFluidState().isEmpty()) return false;
        float hardness = state.getDestroySpeed(blocks, pos);
        return Float.isFinite(hardness) && hardness >= 0;
    }

    // Exact classes, not instanceof: subclasses can be multiblocks, machines or have side effects.
    static boolean simple(Block block) {
        Class<?> type = block.getClass();
        return type == Block.class || type == RotatedPillarBlock.class || type == SlabBlock.class
                || type == StairBlock.class || type == FenceBlock.class || type == WallBlock.class
                || type == TransparentBlock.class || type == StainedGlassBlock.class
                || type == TintedGlassBlock.class || type == IronBarsBlock.class;
    }

    private record Materials(List<? extends String> source, Set<ResourceLocation> blocks, List<TagKey<Block>> tags) {
        static Materials parse(List<? extends String> entries) {
            var blocks = new HashSet<ResourceLocation>();
            var tags = new ArrayList<TagKey<Block>>();
            for (String entry : entries) {
                boolean tag = entry.startsWith("#");
                ResourceLocation id = ResourceLocation.tryParse(tag ? entry.substring(1) : entry);
                if (id == null) continue;
                if (tag) tags.add(TagKey.create(Registries.BLOCK, id));
                else blocks.add(id);
            }
            return new Materials(entries, Set.copyOf(blocks), List.copyOf(tags));
        }

        boolean contains(BlockState state) {
            if (!blocks.isEmpty() && blocks.contains(BuiltInRegistries.BLOCK.getKey(state.getBlock()))) return true;
            for (var tag : tags) if (state.is(tag)) return true;
            return false;
        }
    }
}
