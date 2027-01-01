package su.tactics.tsucolonyzone;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public sealed class MarkerBlock extends Block permits ZoneSignBlock {
    private static final VoxelShape SIGN_SHAPE = Shapes.or(box(1,8,7,15,16,9), box(7,0,7,9,8,9));
    private final boolean sign;

    public MarkerBlock(Properties properties, boolean sign) {
        super(properties);
        this.sign = sign;
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return sign ? SIGN_SHAPE : Shapes.block();
    }

    @Override protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (level instanceof ServerLevel server && !old.is(this)) {
            // Commit after placement hooks have had a chance to roll back the block.
            server.scheduleTick(pos, this, 1);
        }
    }

    @Override protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        ZoneStore store = ZoneStore.get(level);
        if (store.at(pos) == null) store.put(Zone.defaults(pos));
    }

    @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (level instanceof ServerLevel server && !next.is(this)) ZoneStore.get(server).remove(pos);
        super.onRemove(state, level, pos, next, moving);
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer serverPlayer) ServerZones.open(serverPlayer, pos);
        return InteractionResult.sidedSuccess(level.isClientSide());
    }
}
