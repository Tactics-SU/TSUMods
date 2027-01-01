package su.tactics.tsuwrench.nc;

import java.util.Set;
import igentuman.nc.block.UniversalProcessorBlock;
import igentuman.nc.block_entity.UniversalProcessorBE;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import su.tactics.tsuwrench.BlockAdapters;
import su.tactics.tsuwrench.BreakTransaction;

/** NC 1.3.6 stock single-block processors from the .32-final baseline allowlist. */
public final class NcProcessorAdapter implements BlockAdapters.Adapter {
    static final Set<String> PROCESSORS = Set.of("manufactory", "alloy_smelter", "assembler", "centrifuge",
            "chemical_reactor", "crystallizer", "decay_hastener", "electrolyzer", "extractor", "fluid_enricher",
            "fluid_infuser", "fuel_reprocessor", "ingot_former", "isotope_separator", "melter", "pressurizer",
            "rock_crusher", "supercooler", "subatomic_liquifier", "gas_scrubber", "pump", "analyzer",
            "irradiator", "nuclear_furnace", "steam_turbine");

    private static UniversalProcessorBE match(Level level, BlockPos pos, BlockState state) {
        if (!level.hasChunkAt(pos) || state.getBlock().getClass() != UniversalProcessorBlock.class
                || !(state.getBlock().asItem() instanceof BlockItem item) || item.getBlock() != state.getBlock()
                || !(level.getBlockEntity(pos) instanceof UniversalProcessorBE be) || be.isRemoved()) return null;
        var id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return id.getNamespace().equals("nuclearcraft") && PROCESSORS.contains(id.getPath()) && id.getPath().equals(be.name)
                && id.equals(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(be.getType())) ? be : null;
    }

    @Override public boolean matches(Level level, BlockPos pos) {
        return level.hasChunkAt(pos) && match(level, pos, level.getBlockState(pos)) != null;
    }

    @Override public boolean dismantle(ServerPlayer player, BlockPos pos) {
        var level = player.serverLevel();
        if (!level.hasChunkAt(pos)) return false;
        var state = level.getBlockState(pos);
        var be = match(level, pos, state);
        if (be == null) return false;
        return BreakTransaction.pack(player, level, pos, state, be, () -> {
            if (match(level, pos, state) != be) return ItemStack.EMPTY;
            return packedItem(state, be.getType(), be.saveWithoutMetadata(level.registryAccess()));
        });
    }

    static ItemStack packedItem(BlockState state, BlockEntityType<?> type, CompoundTag oldFormat) {
        var packed = new ItemStack(state.getBlock());
        // Keep the original NC item and native placement reader. No mod-specific components or wrapper NBT.
        BlockItem.setBlockEntityData(packed, type, oldFormat);
        packed.set(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY
                .with(UniversalProcessorBlock.FACING, state.getValue(UniversalProcessorBlock.FACING))
                .with(UniversalProcessorBlock.POWERED, state.getValue(UniversalProcessorBlock.POWERED)));
        return packed;
    }
}
