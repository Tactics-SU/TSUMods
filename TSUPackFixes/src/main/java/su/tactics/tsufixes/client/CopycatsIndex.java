package su.tactics.tsufixes.client;

import com.copycatsplus.copycats.CCCreativeTabs;
import com.copycatsplus.copycats.config.FeatureToggle;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.runtime.EmiReloadManager;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Only referenced by the client-side Copycats plugin. No retained registry or stack list. */
public final class CopycatsIndex {
    private CopycatsIndex() {}
    private static volatile Set<Item> indexed;
    private static boolean listening, pending;

    private static Set<Item> disabled() {
        var hidden = new HashSet<Item>();
        for (var group : java.util.List.of(CCCreativeTabs.DECORATIVE, CCCreativeTabs.FUNCTIONAL)) {
            for (var entry : group) {
                if (!FeatureToggle.isEnabled(entry.getId())) hidden.add(entry.asItem());
            }
        }
        return Set.copyOf(hidden);
    }

    // EMI worker, initialize -> creative tabs -> register -> bake. Re-enabling an item
    // during the creative tab pass also needs a fresh index, not just a new filter.
    public static void begin() {
        indexed = disabled();
    }

    public static void register(EmiRegistry registry) {
        var hidden = indexed;
        if (hidden != null && !hidden.isEmpty()) {
            registry.removeEmiStacks(stack -> stack.getKey() instanceof Item item && hidden.contains(item));
        }
    }

    // FeatureToggle queues both callbacks on the client thread. Coalesce them and wait
    // for any in-flight EMI reload. A normal JOIN already rebuilds the index itself.
    public static void changed() {
        if (!listening) {
            NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, CopycatsIndex::tick);
            listening = true;
        }
        pending = true;
    }

    private static void tick(ClientTickEvent.Post event) {
        if (!pending || Minecraft.getInstance().level == null || Minecraft.getInstance().player == null
                || !EmiReloadManager.isLoaded()) return;
        pending = false;
        if (indexed != null && !indexed.equals(disabled())) EmiReloadManager.reload();
    }
}
