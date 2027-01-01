package su.tactics.research;

import com.mojang.serialization.MapCodec;
import java.util.*;
import java.util.stream.Collectors;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import su.tactics.engineering.api.*;
import su.tactics.engineering.api.FixedLayout.Origin;
import su.tactics.multiblocks.api.*;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;

final class Terminal extends BaseEntityBlock {
    static final EnumProperty<Origin> ORIGIN=EnumProperty.create("origin",Origin.class,o->o!=Origin.LEGACY);
    static final Map<Origin,Blueprint> plans=new EnumMap<>(Origin.class);
    private static final Map<Origin,List<Blueprint.Cell>> cores=new EnumMap<>(Origin.class);

    static void registerPlans(Block terminal) {
        for(var origin:ORIGIN.getPossibleValues()) {
            var id=ResourceLocation.parse("tsuresearch:ik2_"+origin.getSerializedName());
            var layout=new CenterLayout(Direction.SOUTH,Laboratory.SECTION.get(),origin);
            var plan=Engineering.centerBlueprint(id,terminal,layout);
            var cells=plan.cells().stream().filter(c->c.option("section")!=null).toList();
            var keys=cells.stream().map(Blueprint.Cell::key).collect(Collectors.toSet());
            if(keys.size()!=8) throw new IllegalStateException("Expected 8 core positions in "+id);
            var rule=Features.Rule.count("center.tsuresearch.empty",keys,Set.of("section"),1,8);
            var entry=new Multiblocks.Entry(plan,terminal,s->s.getValue(HORIZONTAL_FACING),terminal,
                stack->false,level->true);
            Features.register(entry,new Features.Profile("center.tsuresearch."+origin.getSerializedName(),
                List.of(rule),List.of(),(level,pos)->{
                    var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
                    if(chunk==null) return false;
                    var state=chunk.getBlockState(pos);
                    return state.is(terminal) && state.getValue(ORIGIN)==origin;
                },null));
            plans.put(origin,plan);
            cores.put(origin,cells);
        }
    }
    static List<Blueprint.Cell> core(BlockState s) { return cores.get(s.getValue(ORIGIN)); }
    static Blueprint plan(BlockState s) { return plans.get(s.getValue(ORIGIN)); }

    Terminal(Properties p) {
        super(p);
        registerDefaultState(defaultBlockState().setValue(HORIZONTAL_FACING,Direction.NORTH).setValue(ORIGIN,Origin.LOWER_LEFT));
    }
    @Override protected MapCodec<Terminal> codec() { return simpleCodec(Terminal::new); }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b) {
        b.add(HORIZONTAL_FACING,ORIGIN);
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext c) {
        return defaultBlockState().setValue(HORIZONTAL_FACING,c.getHorizontalDirection().getOpposite());
    }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state) { return new Center(pos,state); }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level,BlockState state,BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type,Laboratory.CENTER.get(),(l,p,s,c)->c.tick((ServerLevel)l));
    }
    @Override public void setPlacedBy(Level level,BlockPos pos,BlockState state,LivingEntity entity,ItemStack stack) {
        if(level instanceof ServerLevel server && level.getBlockEntity(pos) instanceof Center c)
            c.placed(server,entity instanceof Player player ? player.getUUID() : null);
    }
    @Override protected void onRemove(BlockState state,Level level,BlockPos pos,BlockState next,boolean moving) {
        if(!next.is(this) && level instanceof ServerLevel server && level.getBlockEntity(pos) instanceof Center c) {
            Progress.get(server).links.removed(c);
            c.feedback.removed(server,plan(state),pos,state.getValue(HORIZONTAL_FACING));
        }
        super.onRemove(state,level,pos,next,moving);
    }
    @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,BlockHitResult hit) {
        if(player instanceof ServerPlayer server && level.getBlockEntity(pos) instanceof Center c)
        {
            boolean allowed=c.stillValid(server);
            if(!allowed || c.capacity(server.serverLevel())==0)
                server.displayClientMessage(c.diagnostic(server.serverLevel()),false);
            if(allowed) c.reopen(server);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
