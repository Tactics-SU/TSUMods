package su.tactics.retrogen;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.fml.ModList;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.UUID;

/** Optional FTB Chunks 2101 API. Cache method handles, never claim state or manager instances. */
record GuardClaims(Method api, Method isLoaded, Method manager, Constructor<?> position, Method getChunk) {
    static GuardClaims load() throws IOException {
        try {
            if (!ModList.get().isLoaded("ftbchunks")) return null;
            String pkg = "dev.ftb.mods.ftbchunks.api.";
            Class<?> api = Class.forName(pkg + "FTBChunksAPI"), iface = Class.forName(pkg + "FTBChunksAPI$API");
            Class<?> manager = Class.forName(pkg + "ClaimedChunkManager"), chunk = Class.forName(pkg + "ClaimedChunk");
            Class<?> pos = Class.forName("dev.ftb.mods.ftblibrary.math.ChunkDimPos");
            Method getChunk = manager.getMethod("getChunk", pos);
            if (!chunk.equals(getChunk.getReturnType())) throw new IOException("Incompatible FTB Chunks claim lookup");
            return new GuardClaims(api.getMethod("api"), iface.getMethod("isManagerLoaded"), iface.getMethod("getManager"),
                    pos.getConstructor(ResourceKey.class, ChunkPos.class), getChunk);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            throw new IOException("FTB Chunks installed but cannot verify claim API", e);
        }
    }

    Object currentManager() throws IOException {
        try {
            Object current = api.invoke(null);
            if (!Boolean.TRUE.equals(isLoaded.invoke(current))) throw new IOException("FTB Chunks manager not loaded");
            Object claims = manager.invoke(current);
            if (claims == null) throw new IOException("FTB Chunks manager not loaded");
            return claims;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            throw new IOException("FTB Chunks manager unavailable", e);
        }
    }

    enum ClaimState { UNCLAIMED, CLAIMED, BOUND, BINDING_MISSING, BINDING_MISMATCH }

    ClaimState inspect(ServerLevel level, ChunkPos chunk, UUID expected) throws IOException {
        try {
            Object claims = currentManager();
            Object pos = position.newInstance(level.dimension(), chunk);
            Object claim = getChunk.invoke(claims, pos);
            if (expected == null) return claim == null ? ClaimState.UNCLAIMED : ClaimState.CLAIMED;
            if (claim == null) return ClaimState.BINDING_MISSING;
            // Only bound coordinates need the ownership API. Resolve on public API types,
            // not implementation classes. Never substitute a player, team owner, rank or name.
            Method data = getChunk.getReturnType().getMethod("getTeamData");
            Method team = data.getReturnType().getMethod("getTeam");
            Method id = team.getReturnType().getMethod("getId");
            if (id.getReturnType() != UUID.class) throw new IOException("Incompatible FTB Chunks team API");
            return expected.equals(id.invoke(team.invoke(data.invoke(claim)))) ? ClaimState.BOUND : ClaimState.BINDING_MISMATCH;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            throw new IOException("FTB Chunks claim lookup unavailable at " + chunk, e);
        }
    }

    void check(ServerLevel level, ChunkPos chunk, UUID expected) throws IOException {
        switch (inspect(level,chunk,expected)) {
            case UNCLAIMED, BOUND -> { }
            case CLAIMED -> throw new IOException("FTB Chunks claim at " + chunk);
            case BINDING_MISSING -> throw new IOException("Required FTB Chunks claim missing at " + chunk);
            case BINDING_MISMATCH -> throw new IOException("FTB Chunks team does not match policy at " + chunk);
        }
    }
}
