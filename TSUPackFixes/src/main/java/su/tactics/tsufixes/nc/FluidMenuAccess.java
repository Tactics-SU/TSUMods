package su.tactics.tsufixes.nc;

import dev.ftb.mods.ftbchunks.FTBChunksWorldConfig;
import dev.ftb.mods.ftbchunks.api.ClaimedChunk;
import dev.ftb.mods.ftbchunks.api.FTBChunksAPI;
import dev.ftb.mods.ftbchunks.api.Protection;
import dev.ftb.mods.ftbchunks.api.ProtectionPolicy;
import dev.ftb.mods.ftblibrary.math.ChunkDimPos;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.FakePlayer;

final class FluidMenuAccess {
    static boolean allows(ServerPlayer player, BlockPos pos, boolean discard) {
        return !(player instanceof FakePlayer) && player.serverLevel().mayInteract(player, pos)
                && (!ModList.get().isLoaded("ftbchunks") || Ftb.allows(player, pos, discard));
    }

    private static final class Ftb {
        static boolean allows(ServerPlayer player, BlockPos pos, boolean discard) {
            var api = FTBChunksAPI.api();
            if (!api.isManagerLoaded()) return false;
            var manager = api.getManager();
            if (FTBChunksWorldConfig.DISABLE_PROTECTION.get() || manager.getBypassProtection(player.getUUID())) return true;
            var chunk = manager.getChunk(new ChunkDimPos(player.serverLevel(), pos));
            if (chunk == null && !FTBChunksWorldConfig.noWilderness(player)) return true;
            // FTB's manager sends an action-bar notice on denial. Apply its pinned policy quietly for real players.
            return permits(Protection.INTERACT_BLOCK, player, pos, chunk)
                    && (!discard || permits(Protection.EDIT_FLUID, player, pos, chunk));
        }

        private static boolean permits(Protection policy, ServerPlayer player, BlockPos pos, ClaimedChunk chunk) {
            return policy.getProtectionPolicy(player, pos, InteractionHand.MAIN_HAND, chunk, null) == ProtectionPolicy.ALLOW;
        }
    }

    private FluidMenuAccess() {}
}
