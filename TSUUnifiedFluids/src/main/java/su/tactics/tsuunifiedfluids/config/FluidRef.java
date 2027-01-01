package su.tactics.tsuunifiedfluids.config;

import java.util.List;

/**
 * One side of a rule: the ids of a fluid and its sibling registry entries.
 * <p>
 * Plain strings only: this class is used from the mixin plugin, before Minecraft classes may be loaded.
 * A {@code null} field means "none" (nothing to suppress / resolve from the canonical fluid at runtime).
 *
 * @param fluid   source fluid id
 * @param flowing flowing fluid ids (candidates; registering none of them is fine)
 * @param block   liquid block id
 * @param bucket  bucket item id
 * @param type    fluid type id ({@code neoforge:fluid_type} registry)
 */
public record FluidRef(String fluid, List<String> flowing, String block, String bucket, String type) {

    public FluidRef {
        flowing = List.copyOf(flowing);
    }

    public String namespace() {
        return namespaceOf(fluid);
    }

    public static String namespaceOf(String id) {
        int i = id.indexOf(':');
        return i < 0 ? "minecraft" : id.substring(0, i);
    }

    public static String pathOf(String id) {
        int i = id.indexOf(':');
        return i < 0 ? id : id.substring(i + 1);
    }

    /** Conventional sibling ids for a merged fluid: covers DeferredRegister, Registrate and most custom schemes. */
    public static FluidRef derived(String fluid) {
        String ns = namespaceOf(fluid);
        String p = pathOf(fluid);
        return new FluidRef(ns + ":" + p,
                List.of(ns + ":flowing_" + p, ns + ":" + p + "_flowing"),
                ns + ":" + p,
                ns + ":" + p + "_bucket",
                ns + ":" + p);
    }

    /** Canonical side given only as a fluid id: everything else is read from the registered fluid at runtime. */
    public static FluidRef canonical(String fluid) {
        return new FluidRef(fluid, List.of(), null, null, null);
    }
}
