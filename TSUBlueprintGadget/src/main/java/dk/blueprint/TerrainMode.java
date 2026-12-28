package dk.blueprint;

import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.VectorHelper;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.direwolf20.buildinggadgets2.util.modes.BaseMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayList;

/** Selection is independent of the copy buffer and belongs to a single dimension. */
public final class TerrainMode extends BaseMode {
    public static final TerrainMode INSTANCE = new TerrainMode();
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(Blueprint.ID, "terrain");
    private static final String KEY = "blueprint_terrain";
    private static final String STONE = "blueprint_terrain_stone";

    static boolean stoneOnly(ItemStack tool) {
        return tool.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getBoolean(STONE);
    }

    static void setStoneOnly(ItemStack tool, boolean enabled) {
        CustomData.update(DataComponents.CUSTOM_DATA, tool, tag -> {
            if (enabled) tag.putBoolean(STONE, true);
            else tag.remove(STONE);
        });
    }

    private TerrainMode() { super(false); }
    @Override public ResourceLocation getId() { return ID; }
    @Override public String i18n() { return "bp.terrain.title"; }
    @Override public ArrayList<StatePos> collectWorld(Direction face, Player player, BlockPos pos, BlockState state) {
        return new ArrayList<>();
    }

    static CopyBounds bounds(ItemStack tool, Player player) {
        var tag = tool.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompound(KEY);
        if (!tag.getString("dim").equals(player.level().dimension().location().toString()))
            return new CopyBounds(GadgetNBT.nullPos, GadgetNBT.nullPos);
        return new CopyBounds(BlockPos.of(tag.getLong("a")),
                tag.contains("b") ? BlockPos.of(tag.getLong("b")) : GadgetNBT.nullPos);
    }

    static void select(Player player, ItemStack tool, BlockPos point, boolean second) {
        var old = bounds(tool, player);
        var tag = new net.minecraft.nbt.CompoundTag();
        tag.putString("dim", player.level().dimension().location().toString());
        tag.putLong("a", (second ? old.start() : point).asLong());
        if (second) tag.putLong("b", point.asLong());
        CustomData.update(DataComponents.CUSTOM_DATA, tool, data -> data.put(KEY, tag));
    }

    static InteractionResultHolder<ItemStack> use(Player player, ItemStack tool) {
        if (player instanceof ServerPlayer sp) {
            var hit = VectorHelper.getLookingAt(player, tool);
            boolean second = player.isShiftKeyDown();
            if (hit.getType() != HitResult.Type.BLOCK || !player.level().isInWorldBounds(hit.getBlockPos()))
                return InteractionResultHolder.fail(tool);
            if (second && bounds(tool, player).start().equals(GadgetNBT.nullPos)) {
                sp.displayClientMessage(Component.translatable("bp.terrain.first"), true);
                return InteractionResultHolder.fail(tool);
            }
            select(player, tool, hit.getBlockPos(), second);
            sp.displayClientMessage(Component.translatable(second ? "bp.terrain.selected" : "bp.terrain.second",
                    hit.getBlockPos().toShortString()), true);
            sp.containerMenu.broadcastChanges();
        }
        return InteractionResultHolder.success(tool);
    }
}
