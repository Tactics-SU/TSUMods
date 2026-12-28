package dk.blueprint;

import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;

/** Sample a one-block rim, then blend heights without lowering any existing surface. */
final class TerrainPlan {
    final BlockPos min, max;
    final ArrayList<StatePos> cells = new ArrayList<>();
    private static final int MISSING = Integer.MIN_VALUE;

    TerrainPlan(CopyBounds bounds) {
        min = BlockPos.min(bounds.start(), bounds.end());
        max = BlockPos.max(bounds.start(), bounds.end());
    }

    void useCobblestone() {
        for (var cell : cells) cell.state = Blocks.COBBLESTONE.defaultBlockState();
    }

    static boolean ground(BlockState state) {
        if (state.hasBlockEntity() || !state.getFluidState().isEmpty()) return false;
        return state.is(BlockTags.DIRT) || state.is(BlockTags.BASE_STONE_OVERWORLD)
                || state.is(BlockTags.BASE_STONE_NETHER) || state.is(BlockTags.SAND)
                || state.is(BlockTags.TERRACOTTA) || state.is(Blocks.COBBLESTONE)
                || state.is(Blocks.COBBLED_DEEPSLATE) || state.is(Blocks.GRAVEL)
                || state.is(Blocks.CLAY) || state.is(Blocks.SANDSTONE) || state.is(Blocks.RED_SANDSTONE)
                || state.is(Blocks.END_STONE) || state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.BEDROCK);
    }

    void collect(ServerLevel level) {
        int width = max.getX() - min.getX() + 3;
        int depth = max.getZ() - min.getZ() + 3;
        int[] floor = new int[width * depth];
        Arrays.fill(floor, MISSING);
        var pos = new BlockPos.MutableBlockPos();
        for (int z = 0; z < depth; z++) for (int x = 0; x < width; x++) {
            int wx = min.getX() + x - 1, wz = min.getZ() + z - 1;
            var chunk = level.getChunkSource().getChunkNow(wx >> 4, wz >> 4);
            if (chunk == null) continue;
            boolean rim = x == 0 || x == width - 1 || z == 0 || z == depth - 1;
            for (int y = max.getY(); y >= min.getY() - 1 && y >= level.getMinBuildHeight(); y--) {
                var state = chunk.getBlockState(pos.set(wx, y, wz));
                if (state.isAir()) continue;
                // A section through a cave roof or wall is not an exposed surface.
                if (y == max.getY() && ground(chunk.getBlockState(pos.set(wx, y + 1, wz)))) break;
                if (ground(state)) floor[z * width + x] = y;
                else if (rim && state.getFluidState().isEmpty() && state.canBeReplaced()) continue;
                break; // Ignore columns occupied by water, plants, buildings or equipment.
            }
        }

        double[] target = smooth(floor, width, depth);
        for (int z = 1; z < depth - 1; z++) for (int x = 1; x < width - 1; x++) {
            int i = z * width + x;
            if (floor[i] == MISSING) continue;
            int top = Math.min(max.getY(), (int)Math.floor(target[i] + .01));
            for (int y = floor[i] + 1; y <= top; y++) {
                var block = top - y < 3 ? Blocks.DIRT : Blocks.COBBLESTONE;
                cells.add(new StatePos(block.defaultBlockState(), new BlockPos(min.getX()+x-1, y, min.getZ()+z-1)));
            }
        }
        cells.sort(Comparator.comparingInt(c -> c.pos.getY()));
    }

    // Discrete harmonic interpolation with a lower obstacle. Missing neighbours carry no weight.
    private static double[] smooth(int[] floor, int width, int depth) {
        double[] h = Arrays.stream(floor).asDoubleStream().toArray();
        int[] offsets = {-1, 1, -width, width};
        double omega = 2 / (1 + Math.sin(Math.PI / Math.min(width, depth)));
        for (int pass = 0; pass < 256; pass++) {
            double change = 0;
            for (int z = 1; z < depth - 1; z++) for (int x = 1; x < width - 1; x++) {
                int i = z * width + x;
                if (floor[i] == MISSING) continue;
                double sum = 0, highest = floor[i];
                int count = 0;
                for (int offset : offsets) {
                    if (floor[i + offset] == MISSING) continue;
                    sum += h[i + offset];
                    highest = Math.max(highest, h[i + offset]);
                    count++;
                }
                if (count == 0) continue;
                double next = Math.clamp(h[i] + omega * (sum / count - h[i]), floor[i], highest);
                change = Math.max(change, Math.abs(next - h[i]));
                h[i] = next;
            }
            if (change < .0001) break;
        }
        return h;
    }
}
