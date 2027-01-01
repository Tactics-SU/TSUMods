package su.tactics.tsuwrench;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.MapCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.conditions.ICondition;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.slf4j.Logger;

@Mod(TsuWrench.ID)
public final class TsuWrench {
    public static final String ID = "tsuwrench";
    public static final String CONFIG_NAME = ID + "-startup.toml";
    public static final ResourceLocation OWN_WRENCH = ResourceLocation.fromNamespaceAndPath(ID, "wrench");
    public static final Logger LOG = LogUtils.getLogger();
    static final ModConfigSpec CONFIG;
    private static final ModConfigSpec.BooleanValue OWN_ENABLED;

    static {
        var builder = new ModConfigSpec.Builder();
        OWN_ENABLED = builder.comment("Allow crafting and using the TSU wrench. Restart both sides after changing.")
                .gameRestart().define("enableOwnWrench", true);
        CONFIG = builder.build();
    }

    public TsuWrench(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.STARTUP, CONFIG, CONFIG_NAME);
        var items = DeferredRegister.createItems(ID);
        items.registerSimpleItem(OWN_WRENCH.getPath(), new Item.Properties().stacksTo(1));
        items.register(modBus);

        DeferredRegister<MapCodec<? extends ICondition>> conditions =
                DeferredRegister.create(NeoForgeRegistries.Keys.CONDITION_CODECS, ID);
        conditions.register("own_wrench_enabled", () -> OwnWrenchEnabled.CODEC);
        conditions.register(modBus);
        modBus.addListener((FMLCommonSetupEvent setup) -> setup.enqueueWork(() -> {
            // Resolve actual items after registration, not during parallel mod construction.
            WrenchClick.install(ToolRegistry.discover(), BlockAdapters.pinnedAdapters());
            ExternalAdapters.collect();
        }));
        modBus.addListener(ExternalParity::packets);
        modBus.addListener(ExternalParity::tasks);
    }

    static boolean ownEnabled() {
        return CONFIG.isLoaded() && OWN_ENABLED.get();
    }

    record OwnWrenchEnabled() implements ICondition {
        static final MapCodec<OwnWrenchEnabled> CODEC = MapCodec.unit(new OwnWrenchEnabled());
        @Override public boolean test(IContext context) { return ownEnabled(); }
        @Override public MapCodec<? extends ICondition> codec() { return CODEC; }
    }
}
