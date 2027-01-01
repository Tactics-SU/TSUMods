package su.tactics.tsuwrench;

import static org.objectweb.asm.Opcodes.*;
import static su.tactics.tsuwrench.IndustrialMachineContract.*;
import static su.tactics.tsuwrench.MachineBytecode.*;
import static su.tactics.tsuwrench.MachinePlatformContract.*;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipFile;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/** A raw MI contract must not be invalidated by an installed add-on's mixins. */
final class IndustrialOverlayContract {
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/";
    private static final String TWEAKS = "net/swedz/mi_tweaks/";
    private static final String ELECTRIC = MACH + "blockentities/multiblocks/AbstractElectricCraftingMultiblockBlockEntity";
    private static final String TIER = MI + "api/energy/CableTier";
    private static final Set<String> PROTECTED = Set.of("onRemove", "onDestroyedByPlayer", "playerDestroy", "playerWillDestroy",
            "onPlace", "onPlaced", "setPlacedBy", "newBlockEntity", "getBlockEntity", "setLevel", "setRemoved", "onLoad",
            "onlyOpCanSetNbt", "place", "onPlaceItemIntoWorld", "updateBlockStateFromTag", "updateCustomBlockEntityTag",
            "updateBlockEntityComponents", "loadInto", "loadAdditional", "loadCustomOnly", "saveAdditional", "saveWithoutMetadata",
            "applyComponentsFromItemStack", "load", "readNbt", "writeNbt", "toNbt", "registerComponents", "getInventory", "dropExtra",
            "link", "unlink", "rematch", "onRematch", "isMatched", "isMatchSuccessful", "getMatchedHatches", "rebuild", "rebuildList",
            "recipeType", "getRecipe", "lambda$new$3", "useWrench");

    static void verify(Path path) throws IOException {
        try (var jar = new ZipFile(path.toFile())) { verify(jar); }
    }

    static void verify(ZipFile jar) throws IOException {
        var names = new HashSet<String>();
        var entries = jar.entries();
        while (entries.hasMoreElements()) {
            var entry = entries.nextElement();
            String name = entry.getName();
            need(names.add(name), "ambiguous add-on archive entry " + name);
            // EI/Tweaks do not ship nested transformers. Can't certify an uninspected mixin overlay.
            need(!name.endsWith(".jar"), "unknown embedded industrial add-on: " + name);
            if (!name.endsWith(".class") || name.equals("module-info.class")) continue;
            try (var in = jar.getInputStream(entry)) {
                var type = readClass(in);
                need(name.equals(type.name + ".class"), "aliased industrial add-on class " + name);
                if (mixinTargets(type).stream().anyMatch(IndustrialOverlayContract::relevant)) checkMixin(type);
            }
        }
    }

    private static boolean relevant(String target) {
        return target.equals(MI + "MI") || target.startsWith(MACH) || target.startsWith(MI + "blocks/") ||
                target.startsWith(MI + "inventory/") || Set.of(BLOCK_ITEM, BE, BLOCK, LEVEL, NEO + "common/CommonHooks",
                MC + "world/item/component/CustomData", MC + "world/level/block/state/BlockBehaviour",
                MC + "world/level/block/state/BlockBehaviour$BlockStateBase").contains(target);
    }

    private static void checkMixin(ClassNode type) throws IOException {
        for (var m : type.methods) {
            var annotations = new ArrayList<AnnotationNode>();
            if (m.visibleAnnotations != null) annotations.addAll(m.visibleAnnotations);
            if (m.invisibleAnnotations != null) annotations.addAll(m.invisibleAnnotations);
            boolean injector = false;
            for (var a : annotations) {
                if (!(a.desc.startsWith(MIXIN + "injection/") || a.desc.startsWith("Lcom/llamalad7/mixinextras/injector/"))) continue;
                injector = true;
                need(value(a, "target") == null && value(a, "method") instanceof List<?>, "unknown mixin selector in " + type.name);
                var selectors = (List<?>) value(a, "method");
                for (Object s : selectors) {
                    need(s instanceof String, "unknown mixin selector in " + type.name);
                    String selector = (String) s;
                    String simple = selector.split("\\(", 2)[0];
                    need(simple.matches("<init>|[a-zA-Z_$][a-zA-Z0-9_$]*"), "unknown mixin selector " + selector + " in " + type.name);
                    if (simple.equals("<init>")) {
                        need(at(a, "RETURN") && guiOnly(type, m), "unknown industrial constructor injection in " + type.name);
                    } else if (PROTECTED.contains(simple)) {
                        need(simple.equals("onRematch") && at(a, "HEAD") && mixinTargets(type).contains(ELECTRIC)
                                && readsOnlyCableTier(type, m), "add-on modifies audited industrial method " + simple + " in " + type.name);
                    }
                }
            }
            need(injector || !PROTECTED.contains(m.name) || annotations.stream().anyMatch(a -> a.desc.equals(MIXIN + "Shadow;")),
                    "add-on can replace audited industrial method " + m.name + " in " + type.name);
        }
    }

    private static boolean at(AnnotationNode a, String point) {
        return a.desc.equals(MIXIN + "injection/Inject;") && !Boolean.TRUE.equals(value(a, "cancellable"))
                && value(a, "slice") == null && value(a, "at") instanceof List<?> list && list.size() == 1
                && list.getFirst() instanceof AnnotationNode at && point.equals(value(at, "value")) && value(at, "shift") == null;
    }

    private static boolean guiOnly(ClassNode type, MethodNode method) {
        // Stock Tweaks adds only GUI components here; registering persistent machine components is not equivalent.
        int add = 0;
        for (var i : method.instructions) {
            if (i.getOpcode() == PUTFIELD || i.getOpcode() == PUTSTATIC || i instanceof org.objectweb.asm.tree.InvokeDynamicInsnNode d
                    && !d.bsm.getOwner().equals("java/lang/invoke/LambdaMetafactory")) return false;
            if (!(i instanceof MethodInsnNode m)) continue;
            if (m.owner.equals(type.name) && m.name.equals("registerGuiComponent") && m.desc.equals("([" + obj(MACH + "gui/GuiComponentServer") + ")V")) {
                add++;
            } else if (!(m.name.equals("<init>") && m.owner.startsWith(TWEAKS + "machine/guicomponent/")
                    || m.owner.equals(TWEAKS + "MITweaks") && m.name.equals("config")
                    || m.owner.equals(TWEAKS + "MITweaksConfig") && m.name.equals("tweaks")
                    || m.owner.equals(TWEAKS + "MITweaksConfig$Tweaks") && m.name.equals("requireWaterBiomeForPump"))) return false;
        }
        return add == 1;
    }

    private static boolean readsOnlyCableTier(ClassNode type, MethodNode method) {
        // HEAD computes a CableTier enum, not item/fluid/energy references. No new retained hatch,
        // no cancellation, and no mutations of the matcher or controller inventories.
        int writes = 0;
        for (var i : method.instructions) {
            if (i instanceof FieldInsnNode f && (i.getOpcode() == PUTFIELD || i.getOpcode() == PUTSTATIC)) {
                if (i.getOpcode() != PUTFIELD || !f.owner.equals(type.name) || !f.name.equals("cableTier") || !f.desc.equals(obj(TIER))) return false;
                writes++;
            }
            if (i.getOpcode() == INVOKEDYNAMIC || i.getOpcode() == AASTORE) return false;
            if (i instanceof MethodInsnNode m && !(m.owner.equals(MATCHER) && Set.of("isMatchSuccessful", "getMatchedHatches").contains(m.name)
                    || m.owner.equals("java/util/List") && m.name.equals("iterator")
                    || m.owner.equals("java/util/Iterator") && Set.of("hasNext", "next").contains(m.name)
                    || m.owner.equals(MI + "api/energy/CableTierHolder") && m.name.equals("getCableTier") && m.desc.equals("()" + obj(TIER)))) return false;
        }
        return writes > 0;
    }

    private IndustrialOverlayContract() {}
}
