package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.items.BaseGadget;
import com.direwolf20.buildinggadgets2.setup.BG2DataComponents;
import com.direwolf20.buildinggadgets2.setup.Config;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** Absolute world coordinates of the model origin, after BG2 has added its paste offset. */
public record AxisLocks(int mask, BlockPos point) {
    private static final String KEY = "blueprint_axes";
    static final int OFFSET_LIMIT = 64;
    static final AxisLocks FREE = new AxisLocks(0, BlockPos.ZERO);

    static boolean supports(ItemStack tool) {
        return Blueprint.supportsPaste(tool)
                && GadgetNBT.getMode(tool) instanceof com.direwolf20.buildinggadgets2.util.modes.Paste;
    }

    public static AxisLocks read(ItemStack tool) {
        if (!supports(tool)) return FREE;
        var tag = tool.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        var values = tag.getIntArray(KEY);
        return values.length == 4 && values[0] > 0 && values[0] <= 7
                ? new AxisLocks(values[0], new BlockPos(values[1], values[2], values[3])) : FREE;
    }

    public BlockPos apply(BlockPos origin) {
        if (mask == 0) return origin;
        return new BlockPos((mask & 1) != 0 ? point.getX() : origin.getX(),
                (mask & 2) != 0 ? point.getY() : origin.getY(),
                (mask & 4) != 0 ? point.getZ() : origin.getZ());
    }

    public static BlockPos origin(ItemStack stack, BlockPos hit) {
        return read(stack).apply(hit.above().offset(GadgetNBT.getRelativePaste(stack)));
    }

    public boolean reachable(Player player, ItemStack stack, BlockPos target) {
        if (mask == 0) return true;
        var level = player.level();
        var projected = target.subtract(GadgetNBT.getRelativePaste(stack)).below();
        return level.isInWorldBounds(target) && level.getWorldBorder().isWithinBounds(target)
                && projected.closerToCenterThan(player.getEyePosition(), Config.RAYTRACE_RANGE.get() + 1.0)
                && level.hasChunkAt(target);
    }

    CompoundTag request(ItemStack tool) {
        var tag = new CompoundTag();
        tag.putString("op", "axes");
        var id = tool.get(BG2DataComponents.GADGET_UUID);
        if (id != null) tag.putUUID("gadget", id);
        tag.putIntArray(KEY, new int[]{mask, point.getX(), point.getY(), point.getZ()});
        return tag;
    }

    CompoundTag request(ItemStack tool, BlockPos offset) {
        var tag = request(tool);
        tag.putIntArray("offset", new int[]{offset.getX(), offset.getY(), offset.getZ()});
        return tag;
    }

    static void update(ServerPlayer player, CompoundTag request) {
        var tool = BaseGadget.getGadget(player);
        if (!supports(tool) || player.containerMenu != player.inventoryMenu
                || !player.isAlive() || player.isSpectator()) return;
        var id = tool.get(BG2DataComponents.GADGET_UUID);
        if (id == null ? request.contains("gadget") : !request.hasUUID("gadget") || !id.equals(request.getUUID("gadget"))) return;
        int[] a = request.getIntArray(KEY).clone();
        if (a.length != 4 || a[0] < 0 || a[0] > 7) return;
        for (int i = 1; i <= 3; i++) if ((a[0] & (1 << (i - 1))) == 0) a[i] = 0;
        var level = player.level();
        if (a[1] < -30000000 || a[1] >= 30000000 || a[3] < -30000000 || a[3] >= 30000000
                || (a[0] & 2) != 0 && level.isOutsideBuildHeight(a[2])) return;
        if (request.contains("offset")) {
            int[] offset = request.getIntArray("offset");
            if (offset.length != 3) return;
            for (int n : offset) if (n < -OFFSET_LIMIT || n > OFFSET_LIMIT) return;
            GadgetNBT.setRelativePaste(tool, new BlockPos(offset[0], offset[1], offset[2]));
        }
        CustomData.update(DataComponents.CUSTOM_DATA, tool, tag -> {
            if (a[0] == 0) tag.remove(KEY);
            else tag.putIntArray(KEY, a);
        });
        player.containerMenu.broadcastChanges();
    }
}
