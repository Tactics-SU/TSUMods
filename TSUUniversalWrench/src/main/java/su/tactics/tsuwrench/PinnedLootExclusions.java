package su.tactics.tsuwrench;

import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.entity.monster.WitherSkeleton;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.common.loot.LootModifier;

/** A code proof and a separate live-data proof are required; neither IDs nor a sample roll suffice. */
final class PinnedLootExclusions {
    private static final String APOTH = "dev.shadowsoffire.apotheosis.";
    private static final String APOTH_MOD = APOTH + "loot.modifiers.";
    private static final String BALM = "net.blay09.mods.balm.";
    private static final String FF = "net.blay09.mods.farmingforblockheads.loot.ModLootModifiers";
    private static final String RELIC = "it.hurts.sskirillss.relics.level.RelicLootModifier";
    private static final String SPECTRUM = "de.dafuqs.spectrum.loot.modifiers.";
    private static final String TROFERS = "trofers.";
    private static final String SUP = "net.mehvahdjukaar.supplementaries.";
    private static final String LOOTJS = "com.almostreliable.lootjs.";
    private static final String CEI = "plus.dragons.createenchantmentindustry.integration.apotheosis.common.";
    private static final ResourceLocation RICH_FARMLAND = ResourceLocation.parse("farmingforblockheads:rich_farmland");

    static boolean noScriptActions() throws ReflectiveOperationException {
        if (!ModList.get().isLoaded("lootjs")) return true;
        Class<?> api = Class.forName(LOOTJS + "LootModificationsAPI", false, PinnedLootExclusions.class.getClassLoader());
        if (!code(api, "lootjs") || staticField(api, "DEBUG_LOOT_MODIFIERS", Boolean.class)
                || !staticField(api, "modifiers", List.class).isEmpty()) return false;
        Class<?> byLocation = sameModule(api, LOOTJS + "core.filters.IdFilter$ByLocation");
        // The default fire-table filter only bypasses actions; do not allow arbitrary script predicates.
        for (Object filter : staticField(api, "FILTERS", List.class)) {
            if (filter.getClass() != byLocation) return false;
        }
        return true;
    }

    static boolean conditionFalse(LootItemCondition condition, LootContext ctx) throws ReflectiveOperationException {
        Class<?> type = condition.getClass();
        return switch (type.getName()) {
            case APOTH + "loot.conditions.KilledByRealPlayerCondition" ->
                    code(type, "real-player") && !ctx.hasParam(LootContextParams.ATTACKING_ENTITY);
            case "twilightforest.loot.conditions.GiantPickUsedCondition" -> code(type, "giant-pick") && noGiantPick(type, condition, ctx);
            default -> false;
        };
    }

    static boolean excludes(IGlobalLootModifier mod, LootContext ctx, ItemStack expected) throws ReflectiveOperationException {
        Class<?> type = mod.getClass();
        var table = ctx.getQueriedLootTableId();
        var state = ctx.getParam(LootContextParams.BLOCK_STATE);
        var entity = ctx.getParam(LootContextParams.THIS_ENTITY);
        if (type.getSuperclass() != LootModifier.class) {
            // Identify the actual two-argument dispatch before trusting the overload in the subclass.
            if (type.getSuperclass() != sameModuleIfContextual(type)) return false;
            return switch (type.getName()) {
                case APOTH_MOD + "AffixConvertLootModifier", APOTH_MOD + "AffixLootModifier", APOTH_MOD + "GemLootModifier" ->
                        !(entity instanceof net.neoforged.neoforge.common.util.FakePlayer)
                                && code(type, "apoth-context") && code(type, type.getSimpleName())
                                && !staticField(sameModule(type, APOTH + "Apotheosis"), "STAGES_LOADED", Boolean.class)
                                && noApotheosisTableEntry(mod, table);
                default -> false;
            };
        }
        return switch (type.getName()) {
            case APOTH_MOD + "AffixHookLootModifier" -> code(type, "affix-hook") && noAffixHooks(type, ctx.getParam(LootContextParams.TOOL));
            case "dev.shadowsoffire.apothic_enchanting.objects.WardenLootModifier" -> code(type, "warden")
                    && !table.equals(staticField(type, "WARDEN_TABLE_ID", ResourceLocation.class));
            case BALM + "neoforge.loot.NeoForgeBalmLootModifier" -> code(type, "balm") && noBalmListener(type, state.getBlock());
            case "com.cyanogen.cognition.loot_modifiers.AddSingleItem" -> code(type, "cognition")
                    && !table.getPath().contains(field(type, mod, "path", String.class));
            case "io.redspace.ironsjewelry.loot.InjectJewelryLootModifier" -> code(type, "jewelry")
                    && !staticField(sameModule(type, "io.redspace.ironsjewelry.loot.LootInjectionHandler"),
                            "TRACKED_LOOT_TABLES", java.util.HashMap.class).containsKey(table);
            case "it.hurts.sskirillss.relics.level.GreedLootModifier" -> code(type, "greed")
                    && table.getPath().startsWith("blocks/") && !state.is(Tags.Blocks.ORES);
            case RELIC -> code(type, "relic") && noRelicTable(type, table.toString());
            case SPECTRUM + "SnifferDiggingAdditionsLootModifier" -> code(type, "sniffer")
                    && !field(type, mod, "targets", List.class).contains(table);
            case SPECTRUM + "TreasureHunterLootModifier" -> code(type, "treasure") && !ctx.hasParam(LootContextParams.DAMAGE_SOURCE);
            case SUP + "platform.ReplaceRopeByConfigModifier" -> code(type, "rope") && !isRope(type, expected);
            case "com.buuz135.sushigocrafting.loot.ItemAmountLootModifier" -> code(type, "sushi")
                    && !sameModule(type, "com.buuz135.sushigocrafting.item.AmountItem").isInstance(expected.getItem());
            case "com.telepathicgrunt.the_bumblezone.loot.neoforge.BeeStingerLootApplier" -> code(type, "stinger") && !(entity instanceof Bee);
            case TROFERS + "neoforge.loot.AddEntityTrophies" -> code(type, "trofers") && noTrophy(type, entity.getType());
            case "dev.shadowsoffire.wstweaks.WSTLootModifier" -> code(type, "wither")
                    && !ctx.hasParam(LootContextParams.DAMAGE_SOURCE) && !(entity instanceof WitherSkeleton);
            default -> false;
        };
    }

    private static boolean code(Class<?> type, String profile) {
        return LootGuardEvidence.matches(type, profile);
    }

    private static Class<?> sameModuleIfContextual(Class<?> type) throws ClassNotFoundException {
        return type.getName().startsWith(APOTH_MOD) ? sameModule(type, APOTH_MOD + "ContextualLootModifier") : null;
    }

    private static boolean noAffixHooks(Class<?> type, ItemStack tool) throws ReflectiveOperationException {
        // The GLM will receive a fresh stack copy, so Placebo's lazy cache cannot supply an old
        // affix/gem view. The audited no-component paths use these current empty defaults.
        // Do not call getGems/getAffixes here: socket count lookup itself posts an event.
        Class<?> components = sameModule(type, APOTH + "Apoth$Components");
        if (tool.has(staticField(components, "SOCKETED_GEMS", DataComponentType.class))
                || tool.has(staticField(components, "AFFIXES", DataComponentType.class))) return false;
        if (ModList.get().isLoaded("create_enchantment_industry")) {
            if (!code(type, "affix-cei")) return false;
            var componentsClass = Class.forName(CEI + "registry.CEIAXDataComponents", false, type.getClassLoader());
            var overlimit = staticField(componentsClass, "OVERLIMIT_AFFIXES", java.util.function.Supplier.class);
            if (tool.has((DataComponentType<?>) overlimit.get())) return false;
        }
        Class<?> affixes = sameModule(type, APOTH + "affix.ItemAffixes");
        Class<?> gems = sameModule(type, APOTH + "socket.SocketedGems");
        Class<?> gem = sameModule(type, APOTH + "socket.gem.GemInstance");
        return field(affixes, staticField(affixes, "EMPTY", affixes), "affixes", Map.class).isEmpty()
                && field(gems, staticField(gems, "EMPTY", gems), "gems", List.class).isEmpty()
                && field(gem, staticField(gem, "EMPTY", gem), "slot", Integer.class) == -1;
    }

    private static boolean noApotheosisTableEntry(IGlobalLootModifier mod, ResourceLocation table) throws ReflectiveOperationException {
        Class<?> type = mod.getClass();
        Class<?> matcherClass = sameModule(type, APOTH + "util.LootPatternMatcher");
        boolean conversion = type.getName().equals(APOTH_MOD + "AffixConvertLootModifier");
        String entryName = switch (type.getSimpleName()) {
            case "AffixConvertLootModifier" -> "AffixConversionEntry";
            case "AffixLootModifier" -> "AffixTableEntry";
            case "GemLootModifier" -> "GemTableEntry";
            default -> throw new IllegalArgumentException();
        };
        Class<?> entryClass = sameModule(type, type.getName() + "$" + entryName);
        for (Object entry : field(type, mod, "entries", List.class)) {
            var matcher = field(entryClass, entry, "pattern", matcherClass);
            var domain = field(matcherClass, matcher, "domain", Optional.class);
            if (domain.isPresent() && !((String) domain.get()).equals(table.getNamespace())) continue;
            if (field(matcherClass, matcher, "pathRegex", Pattern.class).matcher(table.getPath()).matches()) {
                // Only conversion has the explicit early exit on the first matched entry with chance <= 0.
                return conversion && field(entryClass, entry, "chance", Float.class) <= 0F;
            }
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private static boolean noGiantPick(Class<?> type, Object condition, LootContext ctx) throws ReflectiveOperationException {
        // Do not execute the predicate. Read the actual registered attachment; as in Twilight's
        // check, NeoForge can lazily initialize it for a player who has never used the pick.
        var target = field(type, condition, "target", LootContext.EntityTarget.class);
        if (!(ctx.getParamOrNull(target.getParam()) instanceof Player player)) return true;
        Class<?> attachment = sameModule(type, "twilightforest.components.entity.GiantPickaxeMiningAttachment");
        var supplier = staticField(sameModule(type, "twilightforest.init.TFDataAttachments"), "GIANT_PICKAXE_MINING", java.util.function.Supplier.class);
        Object data = player.getData(supplier);
        return field(attachment, data, "mining", Long.class) != player.level().getGameTime()
                || field(attachment, data, "giantBlockConversion", Integer.class) <= 0;
    }

    private static boolean noRelicTable(Class<?> type, String lootTable) throws ReflectiveOperationException {
        Class<?> config = sameModule(type, "it.hurts.sskirillss.relics.config.LootConfigData");
        if (staticField(sameModule(type, "it.hurts.sskirillss.relics.init.RelicsConfigs"), "LOOT_CONFIG", config).getClass() != config) return false;
        Class<?> cache = sameModule(type, RELIC + "$LootEntryCache");
        Class<?> regex = sameModule(type, RELIC + "$RegexEntry");
        Class<?> string = sameModule(type, RELIC + "$StringEntry");
        for (Object entry : staticField(type, "LOOT_ENTRIES", List.class)) {
            for (Object target : field(cache, entry, "tables", List.class)) {
                if (target.getClass() == regex) {
                    if (field(regex, target, "entry", Pattern.class).matcher(lootTable).matches()) return false;
                } else if (target.getClass() == string) {
                    if (lootTable.equals(field(string, target, "entry", String.class))) return false;
                } else return false;
            }
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private static boolean isRope(Class<?> type, ItemStack expected) throws ReflectiveOperationException {
        return expected.is((TagKey<net.minecraft.world.item.Item>) staticField(sameModule(type, SUP + "reg.ModTags"), "ROPES", TagKey.class));
    }

    private static boolean noTrophy(Class<?> type, Object entityType) throws ReflectiveOperationException {
        var registry = (Optional<?>) sameModule(type, TROFERS + "registry.ModRegistries").getMethod("entityDrops").invoke(null);
        if (registry.isEmpty()) return true;
        Class<?> entryType = sameModule(type, TROFERS + "data.EntityDrops");
        for (Object entry : (Registry<?>) registry.get()) {
            if (field(entryType, entry, "entities", Set.class).contains(entityType)) return false;
        }
        return true;
    }

    private static boolean noBalmListener(Class<?> balm, Object block) throws ReflectiveOperationException {
        var runtime = sameModule(balm, BALM + "neoforge.NeoForgeBalmRuntime");
        var liveRuntime = staticField(sameModule(balm, BALM + "api.Balm"), "runtime", runtime);
        var tableType = sameModule(balm, BALM + "common.CommonBalmLootTables");
        var tables = field(runtime, liveRuntime, "lootTables", tableType);
        var live = field(tableType, tables, "lootModifiers", Map.class);
        if (live.isEmpty()) return true;
        if (live.size() != 1 || block instanceof BonemealableBlock) return false;
        var listener = live.get(RICH_FARMLAND);
        if (listener == null || !listener.getClass().isHidden()) return false;
        var initializer = listener.getClass().getNestHost();
        if (!initializer.getName().equals(FF) || !code(initializer, "rich-farmland")) return false;
        // Verify the exact stateless callback, not every listener with this ID. The audited
        // initializer has one register call. Capture it on a private proxy, not the live Balm registry.
        for (var field : listener.getClass().getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers())) return false;
        }
        Class<?> api = sameModule(balm, BALM + "api.loot.BalmLootTables");
        List<Object> captured = new ArrayList<>(1);
        Object capture = Proxy.newProxyInstance(api.getClassLoader(), new Class<?>[] {api}, (self, method, args) -> {
            if (!method.getName().equals("registerLootModifier") || !RICH_FARMLAND.equals(args[0])) throw new IllegalStateException();
            captured.add(args[1]);
            return null;
        });
        initializer.getMethod("initialize", api).invoke(null, capture);
        return captured.size() == 1 && captured.getFirst().getClass() == listener.getClass();
    }

    private static Class<?> sameModule(Class<?> anchor, String name) throws ClassNotFoundException {
        Class<?> type = Class.forName(anchor.getModule(), name);
        if (type == null) throw new ClassNotFoundException(name);
        return type;
    }

    private static <T> T staticField(Class<?> type, String name, Class<T> valueType) throws ReflectiveOperationException {
        return field(type, null, name, valueType);
    }

    private static <T> T field(Class<?> type, Object instance, String name, Class<T> valueType) throws ReflectiveOperationException {
        var f = type.getDeclaredField(name);
        if (Modifier.isStatic(f.getModifiers()) != (instance == null) || (instance != null && instance.getClass() != type)) {
            throw new IllegalArgumentException("Not " + type.getName() + "#" + name);
        }
        f.setAccessible(true);
        return valueType.cast(Objects.requireNonNull(f.get(instance)));
    }

    private PinnedLootExclusions() {}
}
