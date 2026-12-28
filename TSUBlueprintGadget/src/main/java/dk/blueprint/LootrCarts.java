package dk.blueprint;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import noobanidus.mods.lootr.common.api.LootrAPI;
import noobanidus.mods.lootr.common.entity.LootrChestMinecartEntity;

import java.util.HashMap;
import java.util.Map;

/** Вагонетка следует за скопированным рельсом либо за полом под ней.
 * Скорость, пассажиры и состояние открытия не переносятся. */
final class LootrCarts {
    static Map<BlockPos, ListTag> capture(ServerPlayer player, AABB bounds) {
        var level = player.serverLevel();
        var result = new HashMap<BlockPos, ListTag>();
        if (!player.isCreative()) return result;
        for (var cart : level.getEntitiesOfClass(LootrChestMinecartEntity.class, bounds)) {
            if (!bounds.contains(cart.position())) continue;
            var anchor = cart.blockPosition();
            if (!(level.getBlockState(anchor).getBlock() instanceof BaseRailBlock)) anchor = anchor.below();
            if (!bounds.contains(anchor.getCenter())) continue;
            var record = new CompoundTag();
            var provider = LootrAPI.resolveEntity(cart);
            LootrBridge.saveTable(provider != null ? provider : cart, record);
            var delta = cart.position().subtract(Vec3.atCenterOf(anchor));
            record.putDouble("x", delta.x);
            record.putDouble("y", delta.y);
            record.putDouble("z", delta.z);
            record.putFloat("yaw", cart.getYRot());
            result.computeIfAbsent(anchor, key -> new ListTag()).add(record);
        }
        return result;
    }

    static boolean restore(ServerPlayer player, BlockPos support, CompoundTag data, int turns, boolean mirrored) {
        if (!player.isCreative()) return true;
        var level = player.serverLevel();
        boolean ok = true;
        for (var entry : data.getList("carts", Tag.TAG_COMPOUND)) {
            var record = (CompoundTag) entry;
            double x = record.getDouble("x"), z = record.getDouble("z");
            if (mirrored) x = -x;
            for (int i = 0; i < turns; i++) {
                double oldX = x;
                x = -z;
                z = oldX;
            }
            var point = Vec3.atCenterOf(support).add(x, record.getDouble("y"), z);
            var cart = new LootrChestMinecartEntity(level, point.x, point.y, point.z);
            if (!level.mayInteract(player, cart.blockPosition())
                    || !level.getEntitiesOfClass(AbstractMinecart.class, cart.getBoundingBox()).isEmpty()) {
                ok = false;
                continue;
            }
            if (record.contains("table")) {
                cart.setLootTable(LootrBridge.table(record));
                cart.setLootTableSeed(LootrBridge.newSeed(level, record));
            }
            cart.setYRot((mirrored ? -1 : 1) * record.getFloat("yaw") + turns * 90);
            ok &= level.addFreshEntity(cart);
        }
        return ok;
    }
}
