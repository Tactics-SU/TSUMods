package su.tactics.research;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;

public final class Gate {
    private Gate() {}

    public static boolean manual(ServerPlayer player, ResourceLocation recipe) {
        var tech = Rules.required(recipe);
        return tech == null || Progress.get(player.serverLevel()).has(Ownership.player(player),tech);
    }

    public static boolean machine(BlockEntity machine, java.util.UUID placer, ResourceLocation recipe) {
        var tech = Rules.required(recipe);
        if (tech == null) return true;
        return machine != null && machine.getLevel() instanceof ServerLevel level
            && Progress.get(level).has(Ownership.machine(machine,placer),tech);
    }
}
