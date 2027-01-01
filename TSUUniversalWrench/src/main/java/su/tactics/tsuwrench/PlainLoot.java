package su.tactics.tsuwrench;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import java.math.BigDecimal;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootTable;

final class PlainLoot {
    static ItemStack verify(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state,
                            ResourceLocation blockId, ResourceLocation primary, ResourceLocation itemId, ItemStack expected,
                            boolean requireNoGlobalModifier) {
        var key = state.getBlock().getLootTable();
        var location = key.location();
        if (!location.equals(blockId.withPrefix("blocks/")) && !location.equals(primary.withPrefix("blocks/"))) return ItemStack.EMPTY;
        // Inspect the active decoded table, not a stale JAR resource or one lucky RNG roll.
        var table = level.getServer().reloadableRegistries().getLootTable(key);
        if (table.getClass() != LootTable.class
                || LootTable.DIRECT_CODEC.encodeStart(RegistryOps.create(JsonOps.INSTANCE, level.registryAccess()), table)
                    .result().filter(json -> isOneItem(json, itemId.toString())).isEmpty()) return ItemStack.EMPTY;
        if (requireNoGlobalModifier && !PlainDropModifiers.noneCanApply(player, level, pos, state, location, expected)) return ItemStack.EMPTY;
        // The real current state/tool/context and NeoForge modifiers must still yield exactly the clean expected item.
        var drops = Block.getDrops(state, level, pos, null, player, player.getMainHandItem().copy());
        if (drops.size() != 1) return ItemStack.EMPTY;
        var one = drops.getFirst();
        return one.getCount() == 1 && ItemStack.isSameItemSameComponents(expected, one) ? expected : ItemStack.EMPTY;
    }

    private static boolean isOneItem(JsonElement json, String id) {
        if (!json.isJsonObject()) return false;
        var root = json.getAsJsonObject();
        if (!only(root, "type", "random_sequence", "pools") || !text(root, "type", "minecraft:block")) return false;
        var pool = oneObject(root, "pools");
        if (pool == null || !only(pool, "rolls", "bonus_rolls", "name", "conditions", "entries")
                || !number(pool, "rolls", 1) || (pool.has("bonus_rolls") && !number(pool, "bonus_rolls", 0))) return false;
        if (pool.has("conditions")) {
            var condition = oneObject(pool, "conditions");
            // No explosion context in pickup; this generated vanilla condition is deterministic here.
            if (condition == null || !only(condition, "condition") || !text(condition, "condition", "minecraft:survives_explosion")) return false;
        }
        var entry = oneObject(pool, "entries");
        return entry != null && only(entry, "type", "name") && text(entry, "type", "minecraft:item") && text(entry, "name", id);
    }

    private static boolean only(JsonObject object, String... keys) { return Set.of(keys).containsAll(object.keySet()); }
    private static boolean text(JsonObject object, String key, String expected) {
        var value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() && expected.equals(value.getAsString());
    }
    private static boolean number(JsonObject object, String key, int expected) {
        var value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                && value.getAsBigDecimal().compareTo(BigDecimal.valueOf(expected)) == 0;
    }
    private static JsonObject oneObject(JsonObject object, String key) {
        var value = object.get(key);
        if (value == null || !value.isJsonArray()) return null;
        var array = value.getAsJsonArray();
        return array.size() == 1 && array.get(0).isJsonObject() ? array.get(0).getAsJsonObject() : null;
    }

    private PlainLoot() {}
}
