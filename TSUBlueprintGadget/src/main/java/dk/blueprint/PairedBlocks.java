package dk.blueprint;

import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** В модели две клетки, в очереди BG2 только низ двери или изножье кровати. */
public final class PairedBlocks {
    private static final ResourceLocation TRAIN = ResourceLocation.parse("create:train_door");

    static boolean supported(BlockState state) {
        if (!(state.getBlock() instanceof DoorBlock || state.getBlock() instanceof BedBlock)) return false;
        var id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return id.getNamespace().equals("minecraft") || id.equals(TRAIN);
    }

    public static boolean secondary(BlockState state) {
        if (!supported(state)) return false;
        return state.getBlock() instanceof BedBlock ? state.getValue(BedBlock.PART) == BedPart.HEAD
                : state.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER;
    }

    static BlockState mate(BlockState state) {
        return state.getBlock() instanceof BedBlock ? state.cycle(BedBlock.PART) : state.cycle(DoorBlock.HALF);
    }

    static Direction direction(BlockState state) {
        var forward = state.getBlock() instanceof BedBlock ? state.getValue(BedBlock.FACING) : Direction.UP;
        return secondary(state) ? forward.getOpposite() : forward;
    }

    static BlockState clean(BlockState state) {
        if (state.getBlock() instanceof BedBlock) return state.setValue(BedBlock.OCCUPIED, false);
        var result = state.setValue(DoorBlock.POWERED, false);
        var visible = state.getBlock().getStateDefinition().getProperty("visible");
        if (visible instanceof net.minecraft.world.level.block.state.properties.BooleanProperty flag)
            result = result.setValue(flag, !state.getValue(DoorBlock.OPEN));
        return result;
    }

    static void onClick(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) {
        if (GadgetMode.COPYING.matches(event.getItemStack()) && event.getUseBlock().isDefault()
                && supported(event.getLevel().getBlockState(event.getPos())))
            event.setUseBlock(net.neoforged.neoforge.common.util.TriState.FALSE);
    }

    static BlockPos other(StatePos cell) {
        return cell.pos.relative(direction(cell.state));
    }

    static void extendMask(List<StatePos> cells, AreaMask grid, java.util.BitSet mask) {
        var min = cells.getFirst().pos;
        for (var c : cells) {
            if (!supported(c.state) || !mask.get(grid.index(c.pos, min))) continue;
            var other = other(c);
            var offset = other.subtract(min);
            if (grid.contains(offset)) mask.set(grid.index(other, min));
        }
    }

    static void capture(ServerPlayer player, BlockPos origin, List<StatePos> cells) {
        var pairs = new HashMap<BlockPos, Integer>();
        for (int i = 0; i < cells.size(); i++) {
            var cell = cells.get(i);
            if (!cell.state.isAir() && !supported(cell.state)) continue;
            var pos = origin.offset(cell.pos);
            if (!player.level().hasChunkAt(pos)) continue;
            var state = player.level().getBlockState(pos);
            if (!supported(state) || state.getDestroySpeed(player.level(), pos) < 0) continue;
            pairs.put(cell.pos, i);
            cells.set(i, new StatePos(clean(state), cell.pos));
        }
        int skipped = 0;
        for (int i : pairs.values()) {
            var cell = cells.get(i);
            var other = pairs.get(other(cell));
            if (other != null && cells.get(other).state == mate(cell.state)) continue;
            cells.set(i, new StatePos(Blocks.VOID_AIR.defaultBlockState(), cell.pos));
            skipped++;
        }
        if (skipped > 0) player.displayClientMessage(Component.translatable("bp.pairPartial", skipped), false);
    }

    private static boolean clear(Level level, Player player, BlockPos pos) {
        return level.isInWorldBounds(pos) && level.getWorldBorder().isWithinBounds(pos)
                && level.hasChunkAt(pos) && level.isEmptyBlock(pos) && level.mayInteract(player, pos);
    }

    public static boolean free(Level level, Player player, BlockPos pos, BlockState state) {
        return clear(level, player, pos) && clear(level, player, pos.relative(direction(state)));
    }

    // Не расширять выделение при загрузке обрезанной схемы или исключении одной половины.
    public static ArrayList<StatePos> plan(ArrayList<StatePos> cells, Level level, Player player,
            BlockPos origin, ItemStack tool) {
        var pairs = new HashMap<BlockPos, BlockState>();
        for (var c : cells) if (supported(c.state)) pairs.put(c.pos, clean(c.state));
        if (pairs.isEmpty()) return cells;
        var result = new ArrayList<StatePos>(cells.size());
        int skipped = 0;
        for (var c : cells) {
            var state = pairs.get(c.pos);
            if (state == null) {
                result.add(c);
                continue;
            }
            if (!appendPair(pairs, result, c, level, player, origin, tool)) skipped++;
        }
        if (skipped > 0) player.displayClientMessage(Component.translatable("bp.pairSkipped", skipped), false);
        return RailPlan.inherit(cells, result);
    }

    static boolean appendPair(java.util.Map<BlockPos, BlockState> pairs, ArrayList<StatePos> result,
            StatePos c, Level level, Player player, BlockPos origin, ItemStack tool) {
        var state = pairs.get(c.pos);
        var partner = other(c);
        if (pairs.get(partner) != mate(state)) {
            return false;
        }
        if (secondary(state)) return true;
        var pos = origin.offset(c.pos);
        var second = origin.offset(partner);
        if (level.hasChunkAt(pos) && level.hasChunkAt(second)
                && level.getBlockState(pos) == state && level.getBlockState(second) == mate(state)) return true;
        if (!(tool.getItem() instanceof Blueprint.Gadget) || !free(level, player, pos, state)
                || EventHooks.onBlockPlace(player, BlockSnapshot.create(level.dimension(), level, second), Direction.UP)) {
            return false;
        }
        result.add(new StatePos(state, c.pos));
        result.add(new StatePos(mate(state), partner));
        return true;
    }

    public static boolean primary(BlockState state) {
        return supported(state) && !secondary(state);
    }

    // BG2 уже списал один предмет. Уведомляем соседей только после установки обеих.
    public static void place(Level level, BlockPos pos, BlockState state) {
        level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        level.setBlock(pos.relative(direction(state)), mate(state), Block.UPDATE_ALL);
        level.updateNeighborsAt(pos, state.getBlock());
    }
}
