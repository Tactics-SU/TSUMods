package su.tactics.tsubiters.breach;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;

/** Optional map query; no static linkage to FTB and no protection checks or team inspection. */
final class StructureClaims {
    private static Access access;
    private static boolean initialized;

    private StructureClaims() {}

    static boolean claimed(ServerLevel level, BlockPos pos) {
        if (!initialized) {
            initialized = true;
            if (ModList.get().isLoaded("ftbchunks")) {
                try {
                    access = Access.resolve();
                } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
                    warnUnavailable();
                }
            }
        }
        if (access == null) return false;
        try {
            return access.claimed(level, pos);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            access = null;
            warnUnavailable();
            return false;
        }
    }

    private static void warnUnavailable() {
        LogUtils.getLogger().warn("FTB Chunks lookup unavailable; TSUBiters will not use claim-only materials.");
    }

    private record Access(Method api, Method managerLoaded, Method manager, Constructor<?> chunkPos, Method getChunk) {
        static Access resolve() throws ReflectiveOperationException {
            String base = "dev.ftb.mods.ftbchunks.api.";
            Class<?> endpoint = Class.forName(base + "FTBChunksAPI");
            Class<?> api = Class.forName(base + "FTBChunksAPI$API");
            Class<?> manager = Class.forName(base + "ClaimedChunkManager");
            Class<?> pos = Class.forName("dev.ftb.mods.ftblibrary.math.ChunkDimPos");
            return new Access(endpoint.getMethod("api"), api.getMethod("isManagerLoaded"), api.getMethod("getManager"),
                    pos.getConstructor(Level.class, BlockPos.class), manager.getMethod("getChunk", pos));
        }

        boolean claimed(ServerLevel level, BlockPos pos) throws ReflectiveOperationException {
            Object current = api.invoke(null);
            return current != null && Boolean.TRUE.equals(managerLoaded.invoke(current))
                    && getChunk.invoke(manager.invoke(current), chunkPos.newInstance(level, pos)) != null;
        }
    }
}
