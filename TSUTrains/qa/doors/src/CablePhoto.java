package dk.trains.wagon.infrastructure;

import appeng.api.parts.PartHelper;
import appeng.api.util.AEColor;
import appeng.core.definitions.AEParts;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

final class CablePhoto {
    static void wire(ServerLevel level, ServerPlayer player, BlockPos bench) {
        for (var pos :
                new BlockPos[] {bench.east(2), bench.south(), bench.south(2), bench.east(3)}) {
            var host = PartHelper.getOrPlacePartHost(level, pos, false, player);
            if (host != null) {
                host.addPart(AEParts.GLASS_CABLE.item(AEColor.TRANSPARENT), null, player);
            }
        }
    }
}
