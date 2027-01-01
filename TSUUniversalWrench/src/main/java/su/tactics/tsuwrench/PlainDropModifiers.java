package su.tactics.tsuwrench;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Field;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.predicates.AllOfCondition;
import net.minecraft.world.level.storage.loot.predicates.AnyOfCondition;
import net.minecraft.world.level.storage.loot.predicates.DamageSourceCondition;
import net.minecraft.world.level.storage.loot.predicates.LootItemBlockStatePropertyCondition;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraft.world.level.storage.loot.predicates.LootItemEntityPropertyCondition;
import net.minecraft.world.level.storage.loot.predicates.LootItemKilledByPlayerCondition;
import net.minecraft.world.level.storage.loot.predicates.MatchTool;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.loot.LootModifier;
import net.neoforged.neoforge.common.loot.LootTableIdCondition;
import org.slf4j.Logger;
import su.tactics.tsuwrench.mixin.CompositeLootConditionAccessor;
import su.tactics.tsuwrench.mixin.LootModifierManagerAccess;

/** An actual result check alone could accept a random global modifier on a lucky roll. */
final class PlainDropModifiers {
    private static final Logger LOG = LogUtils.getLogger();

    static boolean noneCanApply(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state,
                                ResourceLocation table, ItemStack expected) {
        if (!level.getServer().isSameThread()) return false;
        // LootJS also has a post-GLM script action pipeline, outside the NeoForge manager.
        try {
            if (!PinnedLootExclusions.noScriptActions()) return false;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unproved) {
            LOG.debug("Plain pickup {} refused: cannot exclude LootJS actions", table, unproved);
            return false;
        }
        var mods = LootModifierManagerAccess.tsuwrench$active().getAllLootMods();
        if (mods.isEmpty()) return true;
        var params = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(pos))
                .withParameter(LootContextParams.TOOL, player.getMainHandItem().copy())
                .withParameter(LootContextParams.BLOCK_STATE, state).withParameter(LootContextParams.THIS_ENTITY, player)
                .create(LootContextParamSets.BLOCK);
        var ctx = new LootContext.Builder(params).withQueriedLootTableId(table).create(Optional.empty());
        for (var mod : mods) {
            try {
                if (mod instanceof LootModifier loot) {
                    var gate = effectiveGate(loot);
                    if (gate != null && (cannotPass(gate, ctx, 0) || PinnedLootExclusions.excludes(mod, ctx, expected))) continue;
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unproved) {
                LOG.debug("Plain pickup {}: loot guard unavailable for {}", table, mod.getClass().getName(), unproved);
            }
            LOG.debug("Plain pickup {} refused: cannot exclude {}", table, mod.getClass().getName());
            return false;
        }
        return true;
    }

    private static LootItemCondition effectiveGate(LootModifier mod) throws ReflectiveOperationException {
        // apply reads the composed predicate, NOT the separately exposed conditions array.
        // A replaced array entry is not necessarily a change to the actual conjunction.
        if (EFFECTIVE_GATE == null || !LootGuardEvidence.matches(LootModifier.class, "neoforge-apply")) return null;
        var gate = EFFECTIVE_GATE.get(mod);
        return gate != null && gate.getClass() == AllOfCondition.class ? (LootItemCondition) gate : null;
    }

    private static final Field EFFECTIVE_GATE = findGate();

    private static Field findGate() {
        try {
            var gate = LootModifier.class.getDeclaredField("combinedConditions");
            return gate.trySetAccessible() ? gate : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unproved) {
            return null;
        }
    }

    /** Unknown or random conditions prove nothing; never evaluate them as a proof of absence. */
    private static boolean cannotPass(LootItemCondition condition, LootContext ctx, int depth) throws ReflectiveOperationException {
        if (depth >= 64) return false;
        if (condition.getClass() == AnyOfCondition.class) {
            for (var term : ((CompositeLootConditionAccessor) condition).tsuwrench$terms()) {
                if (!cannotPass(term, ctx, depth + 1)) return false;
            }
            return true;
        }
        if (condition.getClass() == AllOfCondition.class) {
            for (var term : ((CompositeLootConditionAccessor) condition).tsuwrench$terms()) {
                if (cannotPass(term, ctx, depth + 1)) return true;
            }
            return false;
        }
        if (condition.getClass() == LootItemEntityPropertyCondition.class) {
            var entityCondition = (LootItemEntityPropertyCondition) condition;
            var entity = ctx.getParamOrNull(entityCondition.entityTarget().getParam());
            // Without a predicate, vanilla returns true even if the target is missing.
            return entityCondition.predicate().filter(p -> entity == null
                    || p.entityType().filter(t -> !t.matches(entity.getType())).isPresent()).isPresent();
        }
        if (condition.getClass() == LootItemKilledByPlayerCondition.class) return !ctx.hasParam(LootContextParams.LAST_DAMAGE_PLAYER);
        if (condition.getClass() == MatchTool.class) {
            var match = (MatchTool) condition;
            var tool = ctx.getParamOrNull(LootContextParams.TOOL);
            if (tool == null) return true;
            // Do not execute arbitrary component/sub-predicates. A missing required component,
            // a non-member tool or a count mismatch already makes the conjunction false.
            return match.predicate().filter(p -> p.items().filter(items -> !tool.is(items)).isPresent()
                    || !p.count().matches(tool.getCount())
                    || p.components().asPatch().entrySet().stream()
                            .anyMatch(entry -> entry.getValue().isPresent() && !tool.has(entry.getKey()))).isPresent();
        }
        if (condition.getClass() == DamageSourceCondition.class) {
            // False without a damage source; do not invoke the nested location/entity predicates.
            return !ctx.hasParam(LootContextParams.ORIGIN) || !ctx.hasParam(LootContextParams.DAMAGE_SOURCE);
        }
        if (condition.getClass() == LootItemBlockStatePropertyCondition.class) return !condition.test(ctx);
        if (condition.getClass() == LootTableIdCondition.class) {
            return LootGuardEvidence.matches(LootTableIdCondition.class, "table-id") && !condition.test(ctx);
        }
        return PinnedLootExclusions.conditionFalse(condition, ctx);
    }

    private PlainDropModifiers() {}
}
