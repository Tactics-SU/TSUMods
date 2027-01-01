package su.tactics.tsuwrench.mi;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.state.BlockState;
import su.tactics.tsuwrench.BlockAdapters;
import su.tactics.tsuwrench.BreakTransaction;
import su.tactics.tsuwrench.IndustrialCompatibility;

/** An audited, individually placeable industrial block. Never serializes a BE or a structure. */
public record IndustrialPartAdapter(ResourceLocation id, String blockClass, String stockLootSha)
        implements BlockAdapters.Adapter {
    private static final String TABLE = "/tsuwrench-industrial-parts.tsv";

    public static void register(List<BlockAdapters.Adapter> adapters) {
        var resource = IndustrialPartAdapter.class.getResourceAsStream(TABLE);
        if (resource == null) throw new IllegalStateException("Missing industrial part table");
        var seen = new HashSet<ResourceLocation>();
        try (var in = new BufferedReader(new InputStreamReader(resource, StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null;) {
                if (line.isBlank() || line.startsWith("#")) continue;
                var cells = line.split("\t", -1);
                if (cells.length != 5 || !cells[4].matches("[0-9a-f]{64}")) {
                    throw new IllegalStateException("Invalid industrial part row: " + line);
                }
                var id = ResourceLocation.parse(cells[0]);
                if (!seen.add(id)) throw new IllegalStateException("Duplicate industrial part: " + id);
                boolean enabled = switch (id.getNamespace()) {
                    case "modern_industrialization" -> IndustrialCompatibility.mi();
                    case "extended_industrialization" -> IndustrialCompatibility.ei();
                    default -> throw new IllegalStateException("Unknown industrial part namespace: " + id);
                };
                if (enabled) adapters.add(new IndustrialPartAdapter(id, cells[2], cells[4]));
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read industrial part table", e);
        }
    }

    @Override public boolean industrial() { return true; }

    private boolean matchesState(BlockState state) {
        var block = state.getBlock();
        return id.equals(BuiltInRegistries.BLOCK.getKey(block)) && block.getClass().getName().equals(blockClass)
                && !state.hasBlockEntity() && !(block instanceof EntityBlock) && state.getFluidState().isEmpty()
                // No property is unaccounted for. A future stateful type needs its own placement/loot contract.
                && state.getValues().isEmpty() && block.asItem() instanceof BlockItem item
                && item.getBlock() == block && id.equals(BuiltInRegistries.ITEM.getKey(item));
    }

    @Override public boolean matches(Level level, BlockPos pos) { return matchesState(level.getBlockState(pos)); }

    @Override public boolean dismantle(ServerPlayer player, BlockPos pos) {
        var level = player.serverLevel();
        var state = level.getBlockState(pos);
        if (!matchesState(state) || level.getBlockEntity(pos) != null) return false;
        return BreakTransaction.pack(player, level, pos, state, null, () -> {
            var table = id.withPath("blocks/" + id.getPath());
            if (!table.equals(state.getBlock().getLootTable().location()) || !hasStockTable(player, table)) return ItemStack.EMPTY;
            // Called at the removal boundary, AFTER the actual BreakEvent. Evaluate loot once with the real
            // wrench (these tables don't require a tool), including NeoForge's global modifiers, with no spawn
            // or XP. The transaction suppresses native playerDestroy; don't query/sweep world item entities.
            var drops = Block.getDrops(state, level, pos, null, player, player.getMainHandItem().copy());
            if (drops.size() != 1) return ItemStack.EMPTY;
            var one = drops.getFirst();
            return one.getCount() == 1 && ItemStack.isSameItemSameComponents(one, new ItemStack(state.getBlock()))
                    && !one.has(DataComponents.BLOCK_ENTITY_DATA) && !one.has(DataComponents.BLOCK_STATE)
                    ? one : ItemStack.EMPTY;
        });
    }

    private boolean hasStockTable(ServerPlayer player, ResourceLocation table) {
        var resource = player.serverLevel().getServer().getResourceManager().getResource(table.withPath("loot_table/" + table.getPath() + ".json"));
        if (resource.isEmpty()) return false;
        try (var in = resource.get().open()) {
            // The approved resources are a few hundred bytes, not arbitrary scripts or tables.
            var bytes = in.readNBytes(4097);
            return bytes.length <= 4096 && stockLootSha.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
        } catch (IOException e) {
            return false;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
