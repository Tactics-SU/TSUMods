package su.tactics.tsurails;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** A visual copy of direct redstone power; never used as a gate or as the source for physics. */
final class RailPower {
    static final BooleanProperty POWERED = BlockStateProperties.POWERED;
    private static final Map<ServerLevel, Map<LevelChunk, List<BlockPos>>> PENDING = new IdentityHashMap<>();

    private RailPower() {}

    static boolean hasTractionPower(ServerLevel level, BlockPos pos) {
        return level.hasNeighborSignal(pos);
    }

    private static boolean tracksPower(BlockState state) {
        return state.getBlock() instanceof RouteRail.Boost || state.getBlock() instanceof Signal.Boost;
    }

    static void sync(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!tracksPower(state)) return;
        boolean powered = hasTractionPower(level,pos);
        if (state.getValue(POWERED) != powered) {
            level.setBlock(pos,state.setValue(POWERED,powered),Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }

    static void loadChunk(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getChunk() instanceof LevelChunk chunk)) return;
        // findBlocks skips sections whose palette has no matching state. No world scan, even on upgrade.
        List<BlockPos> rails = new ArrayList<>();
        chunk.findBlocks(RailPower::tracksPower,(pos,state) -> rails.add(pos.immutable()));
        if (!rails.isEmpty()) PENDING.computeIfAbsent(level,unused -> new HashMap<>()).put(chunk,rails);
    }

    static void afterTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var chunks = PENDING.get(level);
        if (chunks == null) return;
        chunks.entrySet().removeIf(entry -> {
            var pos = entry.getKey().getPos();
            // ChunkEvent.Load fires before the chunk is accessible. Do not query power during that event.
            if (level.getChunkSource().getChunkNow(pos.x,pos.z) != entry.getKey()) return false;
            var rails = entry.getValue();
            rails.removeIf(rail -> {
                // A strongly powered neighboring conductor may read a further block. Never load a chunk to sample it.
                if (!level.hasChunksAt(rail.offset(-2,0,-2),rail.offset(2,0,2))) return false;
                sync(level,rail);
                return true;
            });
            return rails.isEmpty();
        });
        if (chunks.isEmpty()) PENDING.remove(level);
    }

    static void unloadChunk(ChunkEvent.Unload event) {
        var chunks = PENDING.get(event.getLevel());
        if (chunks != null) chunks.remove(event.getChunk());
    }

    static void unloadLevel(LevelEvent.Unload event) {
        PENDING.remove(event.getLevel());
    }
}
