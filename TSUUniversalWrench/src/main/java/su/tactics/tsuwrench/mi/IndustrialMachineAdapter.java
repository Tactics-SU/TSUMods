package su.tactics.tsuwrench.mi;

import aztech.modern_industrialization.machines.MachineBlock;
import aztech.modern_industrialization.machines.blockentities.AbstractCraftingMachineBlockEntity;
import aztech.modern_industrialization.machines.multiblocks.HatchBlockEntity;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import su.tactics.tsuwrench.BlockAdapters;
import su.tactics.tsuwrench.BreakTransaction;
import su.tactics.tsuwrench.IndustrialCompatibility;

/** Each exact block/item/type tuple has one audited owner, BE class and native payload schema. */
public record IndustrialMachineAdapter(ResourceLocation id, String entityClass, Set<String> required)
        implements BlockAdapters.Adapter {
    public static final String FORMAT = "tsuwrench:industrial_v1";
    private static final Pattern OVERCLOCK = Pattern.compile("overclock[0-9]+[.,][0-9]{2}");
    private static final Map<ResourceLocation, IndustrialMachineAdapter> TARGETS = targets();

    private static Map<ResourceLocation, IndustrialMachineAdapter> targets() {
        var result = new LinkedHashMap<ResourceLocation, IndustrialMachineAdapter>();
        var resource = IndustrialMachineAdapter.class.getResourceAsStream("/tsuwrench-industrial-ids.tsv");
        if (resource == null) throw new IllegalStateException("Missing industrial target table");
        try (var in = new BufferedReader(new InputStreamReader(resource, StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null;) {
                if (line.isBlank() || line.startsWith("#")) continue;
                var cells = line.split("\t", -1);
                if (cells.length != 3) throw new IllegalStateException("Invalid industrial target table row: " + line);
                var id = ResourceLocation.parse(cells[0]);
                var old = result.put(id, new IndustrialMachineAdapter(id, cells[1], Set.of(cells[2].split(","))));
                if (old != null) throw new IllegalStateException("Duplicate industrial ID: " + id);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read industrial target table", e);
        }
        return Map.copyOf(result);
    }

    private boolean available() {
        return switch (id.getNamespace()) {
            case "modern_industrialization" -> IndustrialCompatibility.mi();
            case "extended_industrialization" -> IndustrialCompatibility.ei();
            case "mi_tweaks" -> IndustrialCompatibility.tweaks();
            default -> false;
        };
    }

    public static void register(List<BlockAdapters.Adapter> adapters) {
        TARGETS.values().stream().filter(IndustrialMachineAdapter::available).forEach(adapters::add);
    }

    private boolean matchesBlock(BlockState state) {
        var block = state.getBlock();
        return block.getClass() == MachineBlock.class && BuiltInRegistries.BLOCK.getKey(block).equals(id)
                && block.asItem() instanceof BlockItem item && item.getBlock() == block
                && BuiltInRegistries.ITEM.getKey(item).equals(id);
    }

    @Override public boolean industrial() { return true; }
    @Override public boolean matches(Level level, BlockPos pos) { return matchesBlock(level.getBlockState(pos)); }

    private boolean matchesEntity(BlockEntity be) {
        return be != null && be.getClass().getName().equals(entityClass)
                && id.equals(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(be.getType())) && be.getType().isValid(be.getBlockState());
    }

    @Override public boolean dismantle(ServerPlayer player, BlockPos pos) {
        var level = player.serverLevel();
        var state = level.getBlockState(pos);
        var be = level.getBlockEntity(pos);
        if (!matchesBlock(state) || !matchesEntity(be)) return false;
        return BreakTransaction.pack(player, level, pos, state, be, () -> {
            // Checked again after protection events. A stock matcher keeps live slot/EU references until rematch.
            if (be instanceof HatchBlockEntity hatch && HatchReferences.busy(hatch)) {
                player.displayClientMessage(Component.translatable("message.tsuwrench.hatch_busy"), true);
                return ItemStack.EMPTY;
            }
            var registries = level.registryAccess();
            var local = be.saveWithoutMetadata(registries);
            local.remove("placer");
            if (!valid(local)) return ItemStack.EMPTY;
            if (local.getLong("usedEnergy") > 0 && be instanceof AbstractCraftingMachineBlockEntity crafter) {
                var recipe = ResourceLocation.tryParse(local.getString("activeRecipe"));
                if (recipe == null || crafter.recipeType().getRecipe(level, recipe) == null) return ItemStack.EMPTY;
            }
            // Exercise the real load path before any block removal. This is a worldless instance of EXACTLY
            // this approved type, never an arbitrary BE; it cannot attach to a controller or register a network.
            var trial = ((MachineBlock) state.getBlock()).newBlockEntity(pos, state);
            if (!matchesEntity(trial)) return ItemStack.EMPTY;
            trial.loadCustomOnly(local.copy(), registries);
            var decoded = trial.saveWithoutMetadata(registries);
            decoded.remove("placer");
            if (!local.equals(decoded)) return ItemStack.EMPTY; // clamp, unsupported data or noncanonical state
            local.putInt(FORMAT, 1);
            var stack = new ItemStack(state.getBlock());
            BlockItem.setBlockEntityData(stack, be.getType(), local);
            stack.set(DataComponents.MAX_STACK_SIZE, 1);
            return stack;
        });
    }

    private boolean valid(CompoundTag data) {
        if (!data.getAllKeys().containsAll(required)) return false;
        for (String key : data.getAllKeys()) {
            if (required.contains(key)) continue;
            if ((key.equals("extractItems") || key.equals("extractFluids") || key.equals("silenced")) && data.contains(key, Tag.TAG_BYTE)) continue;
            if (required.contains("usedEnergy") && key.equals("activeRecipe") && data.contains(key, Tag.TAG_STRING)) continue;
            if (required.contains("burningEuBuffer") && key.equals("burningItemTotalEu") && data.contains(key, Tag.TAG_LONG)) continue;
            if (entityClass.endsWith("SteamCraftingMachineBlockEntity") && data.contains(key, Tag.TAG_INT)
                    && OVERCLOCK.matcher(key).matches()) continue;
            return false;
        }
        for (String key : List.of("usedEnergy", "recipeEnergy", "recipeMaxEu")) {
            // The pinned native crafter writes long and reads int.
            if (required.contains(key) && (!data.contains(key, Tag.TAG_LONG) || data.getLong(key) != data.getInt(key))) return false;
        }
        if (entityClass.startsWith("aztech.modern_industrialization.machines.blockentities.hatches.")) {
            for (String key : List.of("items", "fluids")) {
                for (Tag entry : data.getList(key, Tag.TAG_COMPOUND)) {
                    if (!(entry instanceof CompoundTag slot) || slot.getBoolean("machineLocked")) return false;
                }
            }
        }
        return data.getLong("usedEnergy") == 0 || data.contains("activeRecipe", Tag.TAG_STRING);
    }

    /** The native BlockItem has already loaded this tag when MachineBlock calls BE.onPlaced. */
    private static IndustrialMachineAdapter packedTarget(ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem blockItem) || stack.getCount() != 1) return null;
        var id = BuiltInRegistries.ITEM.getKey(blockItem);
        var target = TARGETS.get(id);
        if (target == null || !target.available() || !target.matchesBlock(blockItem.getBlock().defaultBlockState())) return null;
        var data = stack.get(DataComponents.BLOCK_ENTITY_DATA);
        if (data == null || !data.contains(FORMAT)) return null;
        var tag = data.copyTag();
        if (tag.getInt(FORMAT) != 1 || !id.toString().equals(tag.getString("id"))) return null;
        tag.remove("id");
        tag.remove(FORMAT);
        return target.valid(tag) ? target : null;
    }

    public static boolean packed(ItemStack stack) { return packedTarget(stack) != null; }

    public static boolean preserveOrientation(BlockEntity be, ItemStack stack) {
        var target = packedTarget(stack);
        return target != null && target.matchesEntity(be);
    }
}
