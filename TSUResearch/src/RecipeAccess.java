package su.tactics.research.api;

import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import su.tactics.research.Gate;

/**
 * Read-only server-thread checks for a recipe ID, not an item ID.
 * Call immediately before starting an operation. Never cache across machines or ticks.
 */
public final class RecipeAccess {
    private RecipeAccess() {}

    /** Effective team of the crafting player, or server-wide progress without teams. */
    public static boolean canCraft(ServerPlayer player, ResourceLocation recipe) {
        return Gate.manual(player, recipe);
    }

    /**
     * The claim at the controller takes precedence. Outside a claim pass the placing
     * player's UUID (not the team's), or null when unknown. For a vanilla crafter
     * the built-in placement record is used instead. No optional APIs required.
     */
    public static boolean canProcess(BlockEntity controller, UUID placer, ResourceLocation recipe) {
        return Gate.machine(controller, placer, recipe);
    }
}
