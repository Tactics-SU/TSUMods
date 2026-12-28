package su.tactics.tsubiters;

import java.util.EnumMap;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import su.tactics.tsubiters.breach.Structures;
import su.tactics.tsubiters.waves.SwarmPayload;
import su.tactics.tsubiters.waves.Waves;

@Mod(TSUBiters.ID)
public final class TSUBiters {
    public static final String ID = "tsubiters";
    private static final ResourceKey<CreativeModeTab> SPAWN_EGGS =
            ResourceKey.create(Registries.CREATIVE_MODE_TAB, ResourceLocation.withDefaultNamespace("spawn_eggs"));
    private static final ResourceKey<CreativeModeTab> FUNCTIONAL_BLOCKS =
            ResourceKey.create(Registries.CREATIVE_MODE_TAB, ResourceLocation.withDefaultNamespace("functional_blocks"));
    private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    private static final DeferredHolder<EntityType<?>, EntityType<Nest>> BITER_NEST = registerNest("biter_nest", false);
    private static final DeferredHolder<EntityType<?>, EntityType<Nest>> SPITTER_NEST = registerNest("spitter_nest", true);
    private static final DeferredHolder<Item, NestItem> BITER_NEST_ITEM = ITEMS.register("biter_nest", () -> new NestItem(false));
    private static final DeferredHolder<Item, NestItem> SPITTER_NEST_ITEM = ITEMS.register("spitter_nest", () -> new NestItem(true));

    private static DeferredHolder<EntityType<?>, EntityType<Nest>> registerNest(String path, boolean spitter) {
        return ENTITIES.register(path, () -> EntityType.Builder.<Nest>of(
                (type, level) -> new Nest(type, level, spitter), MobCategory.MISC)
                .sized(.30F, .30F).eyeHeight(.20F).clientTrackingRange(10).build(id(path).toString()));
    }

    private static final Map<BiterTier, DeferredHolder<EntityType<?>, EntityType<Biter>>> TYPES = new EnumMap<>(BiterTier.class);
    private static final Map<BiterTier, DeferredHolder<Item, DeferredSpawnEggItem>> EGGS = new EnumMap<>(BiterTier.class);

    private static final Map<SpitterTier, DeferredHolder<EntityType<?>, EntityType<Spitter>>> SPITTERS = new EnumMap<>(SpitterTier.class);
    private static final Map<SpitterTier, DeferredHolder<Item, DeferredSpawnEggItem>> SPITTER_EGGS = new EnumMap<>(SpitterTier.class);
    private static final DeferredHolder<EntityType<?>, EntityType<AcidSpit>> ACID = ENTITIES.register("acid_spit", () ->
            EntityType.Builder.<AcidSpit>of(AcidSpit::new, MobCategory.MISC).sized(0.24F, 0.24F)
                    .clientTrackingRange(6).updateInterval(1).noSave().build(id("acid_spit").toString()));

    static {
        for (SpitterTier tier : SpitterTier.values()) {
            var type = ENTITIES.register(tier.path(), () -> EntityType.Builder.<Spitter>of(
                    (entity, level) -> new Spitter(entity, level, tier), MobCategory.MONSTER)
                    .sized(tier.width(), tier.height()).eyeHeight(tier.eyeHeight())
                    .clientTrackingRange(8).build(id(tier.path()).toString()));
            SPITTERS.put(tier, type);
            SPITTER_EGGS.put(tier, ITEMS.register(tier.eggPath(), () ->
                    new DeferredSpawnEggItem(type, tier.shellColor(), tier.markingColor(), new Item.Properties())));
        }
        for (BiterTier tier : BiterTier.values()) {
            var type = ENTITIES.register(tier.path(), () -> EntityType.Builder.of(Biter::new, MobCategory.MONSTER)
                    .sized(tier.width(), tier.height()).eyeHeight(tier.eyeHeight())
                    .clientTrackingRange(8).build(id(tier.path()).toString()));
            TYPES.put(tier, type);
            EGGS.put(tier, ITEMS.register(tier.eggPath(), () ->
                    new DeferredSpawnEggItem(type, tier.shellColor(), tier.markingColor(), new Item.Properties())));
        }
    }

    public TSUBiters(IEventBus bus, ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER, NavigationConfig.SPEC);
        Structures.register();
        RouteProviders.register();
        Waves.register();
        bus.addListener(SwarmPayload::register);
        ENTITIES.register(bus);
        ITEMS.register(bus);
        bus.addListener((EntityAttributeCreationEvent event) -> {
            event.put(BITER_NEST.get(), Nest.attributes().build());
            event.put(SPITTER_NEST.get(), Nest.attributes().build());
            TYPES.values().forEach(type -> event.put(type.get(), Biter.attributes().build()));
            SPITTERS.values().forEach(type -> event.put(type.get(), Spitter.attributes().build()));
        });
        // These are validity checks for spawners, not biome spawn-list additions.
        bus.addListener((RegisterSpawnPlacementsEvent event) -> {
            TYPES.values().forEach(type -> event.register(type.get(), SpawnPlacementTypes.ON_GROUND,
                    Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Monster::checkMonsterSpawnRules,
                    RegisterSpawnPlacementsEvent.Operation.REPLACE));
            SPITTERS.values().forEach(type -> event.register(type.get(), SpawnPlacementTypes.ON_GROUND,
                    Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Monster::checkMonsterSpawnRules,
                    RegisterSpawnPlacementsEvent.Operation.REPLACE));
        });
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (SPAWN_EGGS.equals(event.getTabKey())) {
                EGGS.values().forEach(egg -> event.accept(egg.get()));
                SPITTER_EGGS.values().forEach(egg -> event.accept(egg.get()));
            }
            if (FUNCTIONAL_BLOCKS.equals(event.getTabKey())) {
                event.accept(BITER_NEST_ITEM.get());
                event.accept(SPITTER_NEST_ITEM.get());
            }
        });
    }

    public static EntityType<Biter> type(BiterTier tier) {
        return TYPES.get(tier).get();
    }

    public static EntityType<Spitter> type(SpitterTier tier) { return SPITTERS.get(tier).get(); }

    public static EntityType<AcidSpit> acidType() { return ACID.get(); }

    public static EntityType<Nest> nestType(boolean spitter) { return (spitter ? SPITTER_NEST : BITER_NEST).get(); }

    public static Item nestItem(boolean spitter) { return (spitter ? SPITTER_NEST_ITEM : BITER_NEST_ITEM).get(); }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(ID, path);
    }
}
