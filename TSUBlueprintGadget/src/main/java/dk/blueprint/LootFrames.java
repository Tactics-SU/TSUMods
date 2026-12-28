package dk.blueprint;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.GlowItemFrame;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.AABB;

import java.util.function.BiConsumer;
import java.util.HashMap;
import java.util.Map;

/** Рамка хранится у опорного блока и поворачивается вместе с ним. */
final class LootFrames {
    static final String PLAIN = "minecraft:item_frame";
    static final String GLOW = "minecraft:glow_item_frame";

    static boolean isFrame(String id) {
        return PLAIN.equals(id) || GLOW.equals(id);
    }

    // Фильтруем только копию счётчиков. В LootVault остаются все исходные предметы.
    static void filter(CompoundTag data, java.util.Set<String> excluded, java.util.Set<String> remaining) {
        if (!excluded.contains(PLAIN) && !excluded.contains(GLOW)) return;
        for (var value : data.getList(LootCell.KEY, net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) value;
            int counts = entry.getInt("frames");
            if (excluded.contains(PLAIN) && count(counts, false, true) > 0) {
                counts &= 0xf0f0;
                remaining.remove(PLAIN);
            }
            if (excluded.contains(GLOW) && count(counts, true, true) > 0) {
                counts &= 0x0f0f;
                remaining.remove(GLOW);
            }
            entry.putInt("frames", counts);
        }
    }

    static Map<BlockPos, ListTag> capture(ServerPlayer player, AABB bounds, boolean enabled) {
        var level = player.serverLevel();
        var frames = new HashMap<BlockPos, ListTag>();
        for (var frame : level.getEntitiesOfClass(ItemFrame.class, bounds)) {
            var facing = frame.getDirection();
            var point = frame.getPos();
            if (!bounds.contains(point.getCenter())) continue;
            boolean special = enabled && LootrBridge.special(frame);
            var item = special ? LootrBridge.display(frame) : frame.getItem();
            if (!player.isCreative() && creativeOnly(special, !item.isEmpty())) continue;
            var record = new CompoundTag();
            record.putInt("face", facing.get3DDataValue());
            record.putInt("rotation", frame.getRotation());
            record.putBoolean("glow", frame instanceof GlowItemFrame);
            record.putBoolean("lootr", special);
            if (!item.isEmpty()) record.put("item", item.save(player.registryAccess()));
            frames.computeIfAbsent(point.relative(facing.getOpposite()), key -> new ListTag()).add(record);
        }
        return frames;
    }

    private static boolean creativeOnly(boolean special, boolean filled) {
        return special || filled;
    }

    private static boolean creativeOnly(CompoundTag frame) {
        return creativeOnly(frame.getBoolean("lootr"), frame.contains("item"));
    }

    // В формате v1 на каждый счётчик отведено 4 бита (до шести граней).
    // Порядок групп — обычные, светящиеся, затем те же два вида для креатива.
    private static int shift(boolean glow, boolean creativeOnly) {
        return (glow ? 4 : 0) + (creativeOnly ? 8 : 0);
    }

    static int counts(ListTag frames) {
        int packed = 0;
        for (var entry : frames) {
            var frame = (CompoundTag) entry;
            packed += 1 << shift(frame.getBoolean("glow"), creativeOnly(frame));
        }
        return packed;
    }

    private static int count(int packed, boolean glow, boolean creative) {
        int empty = (packed >>> shift(glow, false)) & 15;
        return creative ? empty + ((packed >>> shift(glow, true)) & 15) : empty;
    }

    static void costs(int packed, boolean creative, BiConsumer<String, Integer> cost) {
        int plain = count(packed, false, creative);
        int glow = count(packed, true, creative);
        if (plain > 0) cost.accept(PLAIN, plain);
        if (glow > 0) cost.accept(GLOW, glow);
    }

    static boolean restore(ServerPlayer player, BlockPos support, ListTag frames, int turns, boolean mirrored, int counts) {
        boolean ok = true;
        for (var entry : frames) {
            var frame = (CompoundTag) entry;
            if (count(counts, frame.getBoolean("glow"), player.isCreative()) > 0)
                ok &= hang(player, support, frame, turns, mirrored);
        }
        return ok;
    }

    private static boolean hang(ServerPlayer player, BlockPos support, CompoundTag data, int turns, boolean mirrored) {
        boolean special = data.getBoolean("lootr");
        if (!player.isCreative() && creativeOnly(data)) return true;
        var level = player.serverLevel();
        var facing = Direction.from3DDataValue(data.getInt("face"));
        if (mirrored && facing.getAxis() == Direction.Axis.X) facing = facing.getOpposite();
        for (int i = 0; i < turns; i++) facing = Rotation.CLOCKWISE_90.rotate(facing);
        var pos = support.relative(facing);
        if (!level.hasChunkAt(pos) || !level.mayInteract(player, pos)
                || !level.getBlockState(pos).canBeReplaced()) return false;
        boolean glow = data.getBoolean("glow");
        var payment = ItemStack.EMPTY;
        if (!player.isCreative()) {
            var type = glow ? Items.GLOW_ITEM_FRAME : Items.ITEM_FRAME;
            for (var stack : player.getInventory().items)
                if (stack.is(type)) { payment = stack; break; }
            if (payment.isEmpty()) return false;
        }
        var item = ItemStack.parseOptional(player.registryAccess(), data.getCompound("item"));
        ItemFrame frame;
        if (special) {
            if (!LootCapture.lootr()) return false;
            frame = LootrBridge.frame(level, pos, facing, item);
        } else {
            frame = glow ? new GlowItemFrame(level, pos, facing) : new ItemFrame(level, pos, facing);
            if (!item.isEmpty()) frame.setItem(item, false);
        }
        int angle = data.getInt("rotation");
        if (mirrored) angle = -angle;
        if (facing.getAxis().isVertical()) angle += (facing == Direction.UP ? 2 : -2) * turns;
        frame.setRotation(Math.floorMod(angle, 8));
        if (!frame.survives() || !level.getEntitiesOfClass(ItemFrame.class, frame.getBoundingBox()).isEmpty()
                || !level.addFreshEntity(frame)) return false;
        if (!player.isCreative()) payment.shrink(1);
        return true;
    }
}
