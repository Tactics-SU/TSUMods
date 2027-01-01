package su.tactics.tsuwrench;

import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** One player, one dimension, one position and one exact state/BE for a synchronous native player break. */
public final class BreakTransaction {
    private static final ThreadLocal<Attempt> ACTIVE = new ThreadLocal<>();

    public static boolean pack(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state,
                               BlockEntity be, Supplier<ItemStack> snapshot) {
        return pack(player, level, pos, state, be, snapshot, false);
    }

    static boolean packExternal(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state,
                                BlockEntity be, Supplier<ItemStack> snapshot) {
        return pack(player, level, pos, state, be, snapshot, true);
    }

    private static boolean pack(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state,
                                BlockEntity be, Supplier<ItemStack> snapshot, boolean external) {
        if (ACTIVE.get() != null || player.serverLevel() != level || !level.getServer().isSameThread()
                || !level.mayInteract(player, pos) || level.captureBlockSnapshots) return false;
        var attempt = new Attempt(player, level, pos.immutable(), state, be, snapshot, external);
        ACTIVE.set(attempt);
        try {
            // Posts NeoForge's actual BreakEvent, including FTB via Architectury, before reaching removeBlock.
            boolean result = player.gameMode.destroyBlock(pos);
            if (!result || !attempt.removed) {
                if (attempt.started && !attempt.unchanged()) attempt.logUncertain();
                return false;
            }
            var stack = attempt.take();
            return Delivery.give(player, level, pos, stack);
        } catch (RuntimeException | LinkageError failure) {
            if (attempt.started) attempt.logUncertain();
            throw failure;
        } finally {
            ACTIVE.remove();
        }
    }

    public static boolean runNativeBreak(ServerPlayerGameMode mode, ServerLevel level, BlockPos pos, Supplier<Boolean> original) {
        var attempt = ACTIVE.get();
        if (attempt == null || attempt.level != level || !attempt.pos.equals(pos)) return original.get();
        if (attempt.entered || attempt.player.gameMode != mode) return false;
        attempt.entered = true;
        return original.get();
    }

    public static Attempt match(ServerPlayerGameMode mode, BlockPos pos) {
        var attempt = ACTIVE.get();
        return attempt != null && attempt.entered && attempt.player.gameMode == mode && attempt.pos.equals(pos) ? attempt : null;
    }

    public static boolean suppressContents(Level level, BlockPos pos, BlockState state, BlockEntity be) {
        var attempt = ACTIVE.get();
        return attempt != null && attempt.removing && attempt.level == level && attempt.pos.equals(pos)
                && attempt.state == state && attempt.be == be;
    }

    public static boolean replacesExternalContents(Level level, BlockPos pos, BlockState state, BlockEntity be) {
        var attempt = ACTIVE.get();
        return be != null && attempt != null && attempt.external && suppressContents(level, pos, state, be);
    }

    public static final class Attempt {
        private final ServerPlayer player;
        private final ServerLevel level;
        private final BlockPos pos;
        private final BlockState state;
        private final BlockEntity be;
        private final Supplier<ItemStack> snapshot;
        private final boolean external;
        private ItemStack packed = ItemStack.EMPTY;
        private boolean entered, started, removing, removed;

        private Attempt(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state,
                        BlockEntity be, Supplier<ItemStack> snapshot, boolean external) {
            this.player = player;
            this.level = level;
            this.pos = pos;
            this.state = state;
            this.be = be;
            this.snapshot = snapshot;
            this.external = external;
        }

        private boolean unchanged() {
            return level.hasChunkAt(pos) && level.getBlockState(pos) == state && level.getBlockEntity(pos) == be;
        }

        /** Called only after vanilla and NeoForge checks, directly at the removeBlock invocation. */
        public boolean capture(BlockState checkedState) {
            if (started || checkedState != state || level.captureBlockSnapshots || !unchanged()) return false;
            var saved = snapshot.get();
            if (saved.isEmpty() || saved.getCount() != 1 || !unchanged()) return false;
            packed = saved;
            started = removing = true;
            return true;
        }

        public void finish(boolean nativeSuccess) {
            removing = false;
            removed = nativeSuccess && level.hasChunkAt(pos) && !level.getBlockState(pos).is(state.getBlock())
                    && (be == null ? level.getBlockEntity(pos) == null : level.getBlockEntity(pos) != be);
        }

        public boolean replacesLoot(BlockState broken, BlockEntity removedBe) {
            // Once removal started, never fall back to ordinary loot for this exact target, even on uncertainty.
            return started && broken == state && removedBe == be;
        }

        private ItemStack take() {
            var stack = packed;
            packed = ItemStack.EMPTY;
            return stack;
        }

        private void logUncertain() {
            TsuWrench.LOG.error("Uncertain wrench outcome at {} in {}; no retry or second delivery", pos, level.dimension().location());
        }
    }

    private BreakTransaction() {}
}
