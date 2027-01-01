package su.tactics.tsuwrench;

import static org.objectweb.asm.Opcodes.*;
import static su.tactics.tsuwrench.MachineBytecode.*;
import static su.tactics.tsuwrench.MachinePlatformContract.*;
import static su.tactics.tsuwrench.NcMachineContract.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipFile;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.TypeInsnNode;

/** Contract asserted by the Fixes producer; not an authenticity signature. */
final class FixesOwnership {
    static final String MARKER = "META-INF/tsu/nc-dismantle-owner";
    static final byte[] V1 = "v1:tsuwrench\n".getBytes(StandardCharsets.US_ASCII);
    private static final String FIXES = "su/tactics/tsufixes/";
    private static final String STORAGE = FIXES + "mixin/nc/ProcessorStorageMixin";
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/";
    private static final Set<String> OLD = Set.of("QuartzWrenchMixin.class", "PlayerBreakMixin.class",
            "ProcessorDropsMixin.class", "ProcessorPacking.class");
    private static final Set<String> EVENTS = Set.of(NEO + "event/entity/player/PlayerInteractEvent$RightClickBlock",
            NEO + "event/level/BlockEvent$BreakEvent", MC + "server/level/ServerPlayerGameMode");

    /** null = no declaration, not permission to coexist. Recognized legacy is decided separately. */
    static Boolean declared(Path fixes) throws IOException {
        try (var jar = new ZipFile(fixes.toFile())) {
            return inspect(jar);
        }
    }

    static void verify(Path fixes) throws IOException {
        try (var jar = new ZipFile(fixes.toFile())) {
            Boolean marker = inspect(jar);
            need(marker == null || marker, "unknown Fixes owner or conflicting dismantle hooks");
            if (marker == null) verifyUnmarked(jar);
            else if (jar.getEntry(STORAGE + ".class") != null) verifyEnergy(fromZip(jar));
        }
    }

    private static Boolean inspect(ZipFile jar) throws IOException {
        var names = new HashSet<String>();
        var entries = jar.entries();
        while (entries.hasMoreElements()) {
            var entry = entries.nextElement();
            String name = entry.getName();
            if (!names.add(name) || name.endsWith(".jar")) return false;
            if (OLD.contains(name.substring(name.lastIndexOf('/') + 1))) return false;
            if (name.endsWith(".mixins.json") && hasOldMixins(mixinConfig(jar, name))) return false;
            if (!name.endsWith(".class") || name.equals("module-info.class")) continue;
            try (var in = jar.getInputStream(entry)) {
                var type = readClass(in);
                // Reject a versioned/aliased class, not just whichever entry ZipFile.getEntry selected.
                if (!name.equals(type.name + ".class")) return false;
                var targets = mixinTargets(type);
                if (targets.stream().anyMatch(FixesOwnership::ownsGesture)) return false;
                if (targets.contains(GLOBAL) && !(targets.equals(List.of(GLOBAL)) && type.name.equals(STORAGE))) return false;
                if (type.name.equals(STORAGE)) {
                    if (!targets.equals(List.of(GLOBAL))) return false;
                    storage(type);
                }
                for (var method : type.methods) {
                    if (EVENTS.stream().anyMatch(method.desc::contains)) return false;
                    for (var insn : method.instructions) {
                        if (insn instanceof MethodInsnNode m && EVENTS.contains(m.owner) ||
                                insn instanceof TypeInsnNode t && EVENTS.contains(t.desc)) return false;
                    }
                }
            }
        }
        var marker = jar.getEntry(MARKER);
        if (marker == null) return null;
        if (marker.getSize() != V1.length) return false;
        try (var in = jar.getInputStream(marker)) { return Arrays.equals(in.readNBytes(V1.length + 1), V1); }
    }

    private static JsonObject mixinConfig(ZipFile jar, String name) throws IOException {
        var entry = jar.getEntry(name);
        need(entry != null && entry.getSize() >= 0 && entry.getSize() <= 32768, "missing or oversized Fixes config " + name);
        try (var in = jar.getInputStream(entry)) {
            var bytes = in.readNBytes(32769);
            need(bytes.length <= 32768, "oversized Fixes config " + name);
            return JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static boolean hasOldMixins(JsonObject config) {
        for (String section : List.of("mixins", "server", "client")) {
            if (!config.has(section)) continue;
            for (var entry : config.getAsJsonArray(section)) {
                String name = entry.getAsString();
                if (OLD.contains(name.substring(name.lastIndexOf('.') + 1) + ".class")) return true;
            }
        }
        return false;
    }

    private static boolean ownsGesture(String target) {
        return target.equals(PROCESSOR) || target.equals(PROCESSOR_BE) || target.equals(BLOCK_ITEM)
                || target.equals(BE) || target.equals(MC + "world/level/block/Block")
                || target.equals(NEO + "common/CommonHooks") || target.equals(NEO + "event/EventHooks")
                || target.equals(MC + "world/item/ItemStack") || target.equals(MC + "server/level/ServerPlayer")
                || target.startsWith("appeng/") && target.toLowerCase(java.util.Locale.ROOT).contains("wrench")
                || EVENTS.contains(target);
    }

    private static void verifyUnmarked(ZipFile jar) throws IOException {
        // Recognize the historical **non-owner** by positive evidence, not by absence of four names.
        // Its entry point is inert; the enabled NC patch is a storage/layout patch, not a click handler.
        var bytecode = fromZip(jar);
        var mod = bytecode.type(FIXES + "TsuFixes");
        need("tsufixes".equals(value(annotation(mod.visibleAnnotations, mod.invisibleAnnotations,
                "Lnet/neoforged/fml/common/Mod;"), "value")), "unmarked Fixes: missing known mod entry point");
        code(mod, "<init>", "()V", ACC_PUBLIC, NOT_INSTANCE_CODE).exact("unmarked Fixes entry point is inert",
                var(ALOAD, 0), call(INVOKESPECIAL, "java/lang/Object", "<init>", "()V"), op(RETURN));
        need(mod.methods.stream().noneMatch(m -> m.name.equals("<clinit>") || m.name.equals("<init>") && !m.desc.equals("()V")),
                "unknown entry-point initialization in unmarked Fixes");
        var cfg = mixinConfig(jar, "tsufixes.nc.mixins.json");
        need("su.tactics.tsufixes.mixin.nc".equals(cfg.get("package").getAsString()) && !cfg.has("plugin")
                        && cfg.getAsJsonArray("mixins").asList().stream().anyMatch(v -> "ProcessorStorageMixin".equals(v.getAsString())),
                "unmarked Fixes: NC storage mixin not selected");
        storage(bytecode.type(STORAGE));
        verifyEnergy(bytecode);
    }

    private static void storage(ClassNode type) throws IOException {
        String callback = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;";
        String init = "(" + obj(MC + "world/level/block/entity/BlockEntityType") + obj(POS) + obj(STATE)
                + "Ljava/lang/String;" + callback + ")V";
        String io = "(" + obj(NBT) + obj(PROVIDER) + callback + ")V";
        int accepted = 0;
        for (var m : type.methods) {
            if (m.name.equals("<init>")) continue;
            need((m.access & ACC_PRIVATE) != 0, "unexpected processor storage override " + m.name);
            for (var annotations : List.of(m.visibleAnnotations == null ? List.<AnnotationNode>of() : m.visibleAnnotations,
                    m.invisibleAnnotations == null ? List.<AnnotationNode>of() : m.invisibleAnnotations)) {
                for (var a : annotations) {
                    need(!a.desc.equals("Lorg/spongepowered/asm/mixin/Overwrite;") &&
                                    !a.desc.equals("Lorg/spongepowered/asm/mixin/Intrinsic;") &&
                                    !a.desc.startsWith("Lcom/llamalad7/mixinextras/injector/"),
                            "unexpected processor storage override " + m.name);
                    if (!a.desc.startsWith(INJECT)) continue;
                    var at = value(a, "at");
                    if (at instanceof List<?> all && all.size() == 1) at = all.getFirst();
                    Object where = at instanceof AnnotationNode point ? value(point, "value") : null;
                    Object method = value(a, "method");
                    need(!Boolean.TRUE.equals(value(a, "cancellable")) && value(a, "slice") == null && value(a, "target") == null,
                            "unexpected processor storage injection options");
                    int slot = 0;
                    if (a.desc.equals(INJECT + "Inject;") && "RETURN".equals(where)) {
                        if (m.desc.equals(init) && List.of("<init>").equals(method)) slot = 1;
                        if (m.desc.equals(io) && List.of("loadAdditional").equals(method)) slot = 2;
                        if (m.desc.equals(io) && List.of("saveAdditional").equals(method)) slot = 4;
                    } else if (a.desc.equals(INJECT + "ModifyVariable;") && "HEAD".equals(where)
                            && List.of("loadAdditional").equals(method) && Boolean.TRUE.equals(value(a, "argsOnly"))
                            && m.desc.equals("(" + obj(NBT) + ")" + obj(NBT))) slot = 8;
                    need(slot != 0 && (accepted & slot) == 0, "unexpected processor storage injection " + m.name);
                    accepted |= slot;
                }
            }
        }
        need(accepted == 15, "legacy Fixes processor storage hooks are missing");
    }

    private static void verifyEnergy(MachineBytecode bytecode) throws IOException {
        var energy = bytecode.type(FIXES + "nc/ProcessorEnergy");
        need(ENERGY.equals(energy.superName), "Fixes processor energy storage hierarchy");
        var save = code(energy, "serializeNBT", "(" + obj(PROVIDER) + ")" + obj(TAG), ACC_PUBLIC, NOT_INSTANCE_CODE);
        save.key(NBT, "energy", "putLong", "(Ljava/lang/String;J)V");
        save.key(NBT, "capacity", "putLong", "(Ljava/lang/String;J)V");
        // Fixes intentionally keeps charge above nominal capacity. Neither an int reader nor
        // routing this assignment through a capacity-clamping setter is compatible.
        var load = code(energy, "deserializeNBT", "(" + obj(PROVIDER) + obj(TAG) + ")V", ACC_PUBLIC, NOT_INSTANCE_CODE);
        int key = load.once(constant("energy"), "long energy reader");
        load.check(load.matches(key - 2, op(LCONST_0), op(ALOAD), constant("energy"),
                        call(INVOKEVIRTUAL, NBT, "getLong", "(Ljava/lang/String;)J"),
                        call(INVOKESTATIC, "java/lang/Math", "max", "(JJ)J"), member(PUTFIELD, energy.name, "energy", "J")),
                "Fixes must restore full persisted charge");
        load.check(load.count(i -> i instanceof MethodInsnNode m && !(m.owner.equals(NBT) && m.name.equals("getLong")
                        || m.owner.equals(MC + "nbt/LongTag") && m.name.equals("getAsLong")
                        || m.owner.equals("java/lang/Math") && m.name.equals("max"))) == 0,
                "Fixes energy reader introduces an unknown transform");
    }

    private FixesOwnership() {}
}
