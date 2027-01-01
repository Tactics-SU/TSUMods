package su.tactics.tsuwrench;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import su.tactics.tsuwrench.mek.MekConfigurator;

final class ToolRegistry {
    private static final ResourceLocation MEK_CONFIGURATOR = id("mekanism", "configurator");
    private final Map<ResourceLocation, Predicate<ItemStack>> tools;

    private ToolRegistry(Map<ResourceLocation, Predicate<ItemStack>> tools) {
        this.tools = Map.copyOf(tools);
    }

    boolean accepts(ItemStack stack) {
        if (stack.isEmpty()) return false;
        var predicate = tools.get(BuiltInRegistries.ITEM.getKey(stack.getItem()));
        return predicate != null && predicate.test(stack);
    }

    boolean isMekConfigurator(ItemStack stack) {
        return !stack.isEmpty() && tools.containsKey(MEK_CONFIGURATOR)
                && MEK_CONFIGURATOR.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    static ToolRegistry discover() {
        var tools = new HashMap<ResourceLocation, Predicate<ItemStack>>();
        add(tools, TsuWrench.OWN_WRENCH, stack -> TsuWrench.ownEnabled());
        for (var key : new ResourceLocation[] {id("ae2", "certus_quartz_wrench"),
                id("ae2", "nether_quartz_wrench"), id("create", "wrench")}) {
            if (present(key)) add(tools, key, stack -> true);
        }
        if (present(MEK_CONFIGURATOR)) {
            try {
                var item = BuiltInRegistries.ITEM.get(MEK_CONFIGURATOR);
                if (MekConfigurator.supports(item)) {
                    add(tools, MEK_CONFIGURATOR, MekConfigurator::isWrenchMode);
                } else {
                    TsuWrench.LOG.warn("Ignoring {}: missing configurator mode API", MEK_CONFIGURATOR);
                }
            } catch (RuntimeException | LinkageError incompatible) {
                TsuWrench.LOG.warn("Ignoring incompatible Mekanism configurator", incompatible);
            }
        }
        return new ToolRegistry(tools);
    }

    private static boolean present(ResourceLocation key) {
        return ModList.get().isLoaded(key.getNamespace()) && BuiltInRegistries.ITEM.containsKey(key);
    }

    private static ResourceLocation id(String namespace, String path) {
        return ResourceLocation.fromNamespaceAndPath(namespace, path);
    }

    private static void add(Map<ResourceLocation, Predicate<ItemStack>> tools, ResourceLocation id, Predicate<ItemStack> check) {
        if (tools.putIfAbsent(id, check) != null) throw new IllegalStateException("Duplicate wrench ID: " + id);
    }
}
