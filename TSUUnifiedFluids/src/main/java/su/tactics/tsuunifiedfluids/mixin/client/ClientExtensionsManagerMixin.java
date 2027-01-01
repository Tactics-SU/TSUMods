package su.tactics.tsuunifiedfluids.mixin.client;

import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import su.tactics.tsuunifiedfluids.core.Unifier;

/**
 * A merged mod still registers client extensions (fluid rendering) for its FluidType holder, which now
 * resolves to the canonical type, and NeoForge throws on the duplicate. For canonical objects the extension
 * coming from the object's own module (jar) wins; otherwise the first one stays.
 */
@Mixin(targets = "net.neoforged.neoforge.client.extensions.common.ClientExtensionsManager", remap = false)
public abstract class ClientExtensionsManagerMixin {
    @Redirect(method = "register(Ljava/lang/Object;Ljava/util/Map;[Ljava/lang/Object;)V",
            at = @At(value = "INVOKE", target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Object tsuunifiedfluids$put(Map map, Object key, Object value) {
        Object old = map.get(key);
        if (old == null || !Unifier.get().isCanonicalObject(key)) {
            return map.put(key, value); // vanilla behaviour, including the duplicate exception for unrelated clashes
        }
        Module owner = key.getClass().getModule();
        boolean newOwned = value.getClass().getModule() == owner;
        boolean oldOwned = old.getClass().getModule() == owner;
        if (newOwned && !oldOwned) {
            map.put(key, value);
        }
        Unifier.LOG.debug("Duplicate client extension for canonical {}: kept {}", key, newOwned && !oldOwned ? value : old);
        return null;
    }
}
