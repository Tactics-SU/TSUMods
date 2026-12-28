package su.tactics.retrogen;

import java.io.IOException;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherrackBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.Tags;

/** Administrator-approved exact block IDs, intersected with actual feature predicates.
 * A registered block is not necessarily an inert ore host; reject unaudited subclasses. */
final class HostPalette {
    static final int LIMIT=64;
    static List<Block> legacy() { return List.of(Blocks.STONE,Blocks.DEEPSLATE); }
    static List<Block> resolve(List<ResourceLocation> ids,String dimension) throws IOException {
        if(ids.isEmpty()) {
            if(DimensionScope.OVERWORLD.equals(dimension)) return legacy();
            throw new IOException("Policy for "+dimension+" requires exact nonempty hosts block IDs");
        }
        var blocks=new java.util.ArrayList<Block>();
        for(var id:ids) {
            Block b=BuiltInRegistries.BLOCK.getOptional(id).orElseThrow(()->new IOException("Unknown host block "+id));
            // The exact vanilla NetherrackBlock subclass only adds bonemeal behavior.
            boolean safeClass=b.getClass()==Block.class || b==Blocks.NETHERRACK && b.getClass()==NetherrackBlock.class;
            if(!BuiltInRegistries.BLOCK.getKey(b).equals(id) || !safeClass || b.getStateDefinition().getPossibleStates().stream().anyMatch(s->!inert(s)))
                throw new IOException("Unsupported host block "+id+" ("+b.getClass().getName()+"): requires an audited dry non-air block without block entities or ores");
            blocks.add(b);
        }
        return List.copyOf(blocks);
    }
    static boolean inert(BlockState state) {
        return !state.isAir() && !state.hasBlockEntity() && state.getFluidState().isEmpty() && !state.is(Tags.Blocks.ORES);
    }
    // A policy can approve other inert blocks for the operator workflow. External callbacks
    // additionally require actual stone, not any plain Block (e.g. planks or glass).
    static boolean apiStone(BlockState state) {
        return inert(state) && (state.is(Tags.Blocks.STONES) || state.is(Blocks.STONE) || state.is(Blocks.DEEPSLATE)
                || state.is(Blocks.NETHERRACK) || state.is(Blocks.END_STONE));
    }
    private HostPalette() {}
}
