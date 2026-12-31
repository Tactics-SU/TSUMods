package dk.trains.wagon.infrastructure;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.bogey.AbstractBogeyBlock;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;

import java.util.LinkedHashMap;
import java.util.List;

final class WagonItem extends Item {
    final Stock stock;

    WagonItem(Stock stock) {
        super(new Properties().stacksTo(1));
        this.stock = stock;
    }

    @Override
    public void appendHoverText(
            ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        if (stock.cargo()) {
            lines.add(
                    Component.translatable(
                                    CargoEngine.straight(stack)
                                            ? "tsutrains.ends.flat.hint"
                                            : "tsutrains.ends.slope.hint")
                            .withStyle(ChatFormatting.GOLD));
        }
        if (!Sections.usable(stack)) {
            lines.add(
                    Component.translatable("tsutrains.requires_fe").withStyle(ChatFormatting.RED));
        }
        var layout = Sections.of(stack);
        if (layout != null) {
            for (int i = 0; i < 4; i += layout.joined(i / 2) ? 2 : 1) {
                lines.add(
                        Component.literal(
                                        (i + 1)
                                                + (layout.joined(i / 2) ? "–" + (i + 2) : "")
                                                + " · ")
                                .append(
                                        Component.translatable(
                                                "tsutrains.module." + layout.kind(i))));
            }
        }
        if (!stack.has(Livery.TYPE.get())) {
            return;
        }
        var paint = Livery.of(stack);
        for (int i = 0; i < Livery.channels(stock); i++) {
            lines.add(
                    Component.translatable("tsutrains.zone." + i)
                            .append(" · ")
                            .append(
                                    Component.translatable(
                                            "color.minecraft." + paint.color(i).getName()))
                            .withStyle(ChatFormatting.GRAY));
        }
    }

    @Override
    public Component getName(ItemStack stack) {
        return Sections.of(stack) == null
                ? super.getName(stack)
                : Component.translatable("tsutrains.type.7");
    }

    private boolean compatible(BlockState state) {
        return AllBlocks.SMALL_BOGEY.has(state) || Engine.doubleAxle(state);
    }

    private boolean bogey(BlockState state, Direction.Axis axis) {
        return compatible(state) && state.getValue(AbstractBogeyBlock.AXIS) == axis;
    }

    private InteractionResult fail(UseOnContext ctx, String key) {
        if (ctx.getPlayer() != null && !ctx.getLevel().isClientSide) {
            ctx.getPlayer().displayClientMessage(Component.translatable("tsutrains." + key), true);
        }
        return InteractionResult.FAIL;
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        if (!Sections.usable(ctx.getItemInHand())) {
            return fail(ctx, "requires_fe");
        }
        Level level = ctx.getLevel();
        var player = ctx.getPlayer();
        BlockPos first = ctx.getClickedPos();
        BlockState base = level.getBlockState(first);
        if (player == null || !player.mayBuild() || !compatible(base)) {
            return fail(ctx, "bogeys");
        }
        var axis = base.getValue(AbstractBogeyBlock.AXIS);
        Direction back = Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE);
        int span = 0;
        for (int distance : Layout.FRONTS.keySet()) {
            if (bogey(level.getBlockState(first.relative(back, distance)), axis)) {
                span = distance;
                break;
            }
            if (bogey(level.getBlockState(first.relative(back.getOpposite(), distance)), axis)) {
                span = distance;
                back = back.getOpposite();
                break;
            }
        }
        if (span == 0) {
            return fail(ctx, "bogeys");
        }
        int front = Layout.FRONTS.get(span);
        BlockPos origin =
                first.relative(back, -front).relative(back.getClockWise(), -Layout.CENTER);
        var paint = Livery.of(ctx.getItemInHand());
        var layout = Sections.of(ctx.getItemInHand());
        boolean straight = CargoEngine.straight(ctx.getItemInHand());
        var plan = new LinkedHashMap<BlockPos, BlockState>();
        for (int i = 0; i < Layout.LENGTH; i++) {
            for (int j = 0; j < Layout.WIDTH; j++) {
                BlockPos pos = origin.relative(back, i).relative(back.getClockWise(), j);
                boolean pivot = j == Layout.CENTER && (i == front || i == front + span);
                if (level.getBlockState(pos).getBlock() instanceof AbstractBogeyBlock && !pivot) {
                    return fail(ctx, "bogeys");
                }
                (layout == null ? stock : layout.at(i / Sections.STEP))
                        .block
                        .get()
                        .column(plan, pos, back, i, j, paint, straight);
                if (pivot) {
                    plan.remove(pos);
                }
                if (player.isShiftKeyDown()
                        && stock.lowRoofSeries()
                        && stock.powered()
                        && i == stock.profile.driver()
                        && j == Layout.CENTER) {
                    plan.remove(pos.above(2));
                }
            }
        }
        for (var pos : plan.keySet()) {
            if (level.isOutsideBuildHeight(pos)
                    || !level.getWorldBorder().isWithinBounds(pos)
                    || !level.hasChunkAt(pos)
                    || !level.mayInteract(player, pos)
                    || !level.isEmptyBlock(pos)
                    || !level.isUnobstructed(null, Shapes.create(new AABB(pos)))) {
                return fail(ctx, "space");
            }
        }
        if (!level.isClientSide) {
            for (var entry : plan.entrySet()) {
                if (!level.setBlockAndUpdate(entry.getKey(), entry.getValue())) {
                    for (var p : plan.reversed().keySet()) {
                        if (level.getBlockState(p) == plan.get(p)) {
                            level.removeBlock(p, false);
                        }
                    }
                    return fail(ctx, "space");
                }
            }
            if (stock.powered()) {
                Engine.style(level, first);
                Engine.style(level, first.relative(back, span));
            }
            ctx.getItemInHand().consume(1, player);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
