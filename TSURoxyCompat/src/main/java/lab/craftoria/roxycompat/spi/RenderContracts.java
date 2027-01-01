package lab.craftoria.roxycompat.spi;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import static org.objectweb.asm.Opcodes.*;

/** Checks the parts of the render ABI used by our patch without loading game-layer classes. */
final class RenderContracts {
    private static final String AC = "me/cortex/nvidium/";
    private static final String SODIUM = "net/caffeinemc/mods/sodium/client/render/";
    private static final String VOXY = "me/cortex/voxy/client/";
    private static final String PIPELINE = AC + "RenderPipeline";
    private static final String VIEWPORT = SODIUM + "viewport/Viewport";
    private static final String MATRICES = SODIUM + "chunk/ChunkRenderMatrices";
    private static final String WORLD_RENDERER = SODIUM + "SodiumWorldRenderer";
    private static final String SECTION_MANAGER = SODIUM + "chunk/RenderSectionManager";
    private static final Set<String> SODIUM_CLASSES = Set.of(VIEWPORT, MATRICES, WORLD_RENDERER, SECTION_MANAGER);
    private static final String JARJAR = "META-INF/jarjar/metadata.json";
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String AT = "Lorg/spongepowered/asm/mixin/injection/At;";
    private static final String FASTUTIL = "it/unimi/dsi/fastutil/longs/";
    private static final String RENDER_FRAME = "(" + type(VIEWPORT) + type(MATRICES) + "DDD)V";
    static final String STOCK_CALLBACK = VOXY + "mixin/nvidium/MixinRenderPipeline";

    private RenderContracts() {}

    /** Absent Acedium is normal; ambiguous or incompatible candidates are not. */
    static boolean checkCompanions(Path mods) throws IOException {
        List<Path> jars;
        try (var stream = Files.list(mods)) {
            jars = stream.filter(p -> p.getFileName().toString().endsWith(".jar") && Files.isRegularFile(p)).sorted().toList();
        }
        Path acedium = null;
        for (Path jar : jars) {
            try (var zip = openIfZip(jar)) {
                if (zip == null || zip.getEntry(PIPELINE + ".class") == null) continue;
                require(acedium == null, "more than one Acedium render pipeline in mods");
                acedium = jar;
            }
        }
        if (acedium == null) return false;
        try (var zip = new ZipFile(acedium.toFile())) {
            checkAcedium(zip);
        }
        Map<String, ClassNode> sodium = null;
        for (Path jar : jars) {
            try (var zip = openIfZip(jar)) {
                if (zip == null) continue;
                for (var candidate : sodiumImplementations(zip)) {
                    require(sodium == null, "more than one Sodium implementation in mods");
                    sodium = candidate;
                }
            }
        }
        require(sodium != null, "no Sodium implementation in mods");
        checkSodium(sodium);
        return true;
    }

    private static ZipFile openIfZip(Path jar) throws IOException {
        try {
            return new ZipFile(jar.toFile());
        } catch (ZipException ignored) {
            return null; // FML owns reporting broken, unrelated ZIPs.
        }
    }

    private static List<Map<String, ClassNode>> sodiumImplementations(ZipFile zip) throws IOException {
        var found = new ArrayList<Map<String, ClassNode>>();
        if (zip.getEntry(WORLD_RENDERER + ".class") != null) {
            var classes = new HashMap<String, ClassNode>();
            for (String name : SODIUM_CLASSES) classes.put(name, readClass(zip, name));
            found.add(classes);
        }
        var metadata = zip.getEntry(JARJAR);
        if (metadata != null) {
            try (var in = zip.getInputStream(metadata)) {
                // Match the Jar-in-Jar identity, never the outer filename or a version.
                for (var element : json(in, JARJAR).getAsJsonArray("jars")) {
                    var entry = element.getAsJsonObject();
                    var id = entry.getAsJsonObject("identifier");
                    if (!"net.caffeinemc".equals(id.get("group").getAsString())
                            || !"neoforge".equals(id.get("artifact").getAsString())) continue;
                    String path = entry.get("path").getAsString();
                    var nested = zip.getEntry(path);
                    require(nested != null && !nested.isDirectory(), "missing Sodium Jar-in-Jar entry " + path);
                    try (var inner = new ZipInputStream(zip.getInputStream(nested))) {
                        found.add(readSodium(inner));
                    }
                }
            } catch (ClassCastException | IllegalStateException | NullPointerException ex) {
                throw new IOException("invalid Jar-in-Jar metadata in " + Path.of(zip.getName()).getFileName(), ex);
            }
        }
        return found;
    }

    private static Map<String, ClassNode> readSodium(ZipInputStream zip) throws IOException {
        var classes = new HashMap<String, ClassNode>();
        for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
            String path = entry.getName();
            if (!path.endsWith(".class")) continue;
            String name = path.substring(0, path.length() - 6);
            if (SODIUM_CLASSES.contains(name)) {
                require(!classes.containsKey(name), "duplicate entry " + path + " in nested Sodium");
                classes.put(name, readClass(zip, name));
            }
        }
        return classes;
    }

    private static void checkSodium(Map<String, ClassNode> classes) throws IOException {
        for (String type : SODIUM_CLASSES) require(classes.containsKey(type), "missing Sodium class " + type);
        var world = classes.get(WORLD_RENDERER);
        method(world, "instanceNullable", "()" + type(WORLD_RENDERER), ACC_PUBLIC | ACC_STATIC, 0);
        field(world, "renderSectionManager", type(SECTION_MANAGER), 0, ACC_STATIC);
    }

    private static void checkAcedium(ZipFile zip) throws IOException {
        var frame = method(readClass(zip, PIPELINE), "renderFrame", RENDER_FRAME, ACC_PUBLIC,
                ACC_STATIC | ACC_ABSTRACT | ACC_NATIVE);
        require(Arrays.stream(frame.instructions.toArray()).anyMatch(i -> i.getOpcode() == RETURN),
                "Acedium renderFrame has no RETURN injection point");
        field(readClass(zip, AC + "Nvidium"), "IS_ENABLED", "Z", ACC_PUBLIC | ACC_STATIC, 0);
        method(readClass(zip, AC + "compat/SecondaryRenderContext"), "isActive", "()Z", ACC_PUBLIC | ACC_STATIC, 0);
        String sections = AC + "managers/SectionManager";
        method(readClass(zip, AC + "NvidiumWorldRenderer"), "getSectionManager", "()" + type(sections), ACC_PUBLIC, ACC_STATIC);
        var manager = readClass(zip, sections);
        field(manager, "section2id", type(FASTUTIL + "Long2IntOpenHashMap"), 0, ACC_STATIC);
        field(manager, "hiddenSectionKeys", type(FASTUTIL + "LongSet"), 0, ACC_STATIC);
        var accessor = readClass(zip, AC + "mixin/sodium/SodiumWorldRendererAccessor");
        require(targets(accessor, WORLD_RENDERER), "Acedium Sodium accessor targets a different renderer");
        method(accessor, "getRenderSectionManager", "()" + type(SECTION_MANAGER), ACC_PUBLIC | ACC_ABSTRACT, ACC_STATIC);
        String getter = AC + "sodiumCompat/INvidiumWorldRendererGetter";
        String renderer = "()" + type(AC + "NvidiumWorldRenderer");
        method(readClass(zip, getter), "getRenderer", renderer, ACC_PUBLIC | ACC_ABSTRACT, ACC_STATIC);
        var provider = readClass(zip, AC + "mixin/sodium/MixinRenderSectionManager");
        require(provider.interfaces.contains(getter) && targets(provider, SECTION_MANAGER), "Acedium does not install its renderer getter on Sodium");
        method(provider, "getRenderer", renderer, ACC_PUBLIC, ACC_STATIC | ACC_ABSTRACT);
    }

    static void checkRoxy(Path path) throws IOException {
        try (var zip = new ZipFile(path.toFile())) {
            var bridge = readClass(zip, "net/rasanovum/roxy/bridge/RoxyFramebufferBridge");
            int access = ACC_PUBLIC | ACC_STATIC;
            method(bridge, "prepareVoxySource", "()J", access, 0);
            method(bridge, "useMainColorAttachment", "()V", access, 0);
            method(bridge, "restoreFramebuffer", "(J)V", access, 0);
        }
    }

    static void checkRemapped(ZipFile zip) throws IOException {
        String voxyRender = VOXY + "core/VoxyRenderSystem";
        String viewport = type(VOXY + "core/rendering/Viewport");
        var render = readClass(zip, voxyRender);
        method(render, "setupViewport", "(" + type(MATRICES) + "DDD)" + viewport, ACC_PUBLIC, ACC_STATIC);
        method(render, "renderOpaque", "(" + viewport + ")V", ACC_PUBLIC, ACC_STATIC);
        method(readClass(zip, VOXY + "core/IGetVoxyRenderSystem"), "voxy$getRenderSystem",
                "()" + type(voxyRender), ACC_PUBLIC | ACC_ABSTRACT, ACC_STATIC);
        method(readClass(zip, VOXY + "core/util/IrisUtil"), "irisShadowActive", "()Z", ACC_PUBLIC | ACC_STATIC, 0);

        var mask = readClass(zip, "net/rasanovum/roxyhost/RoxyChunkBoundaryMask");
        field(mask, "visible", type(FASTUTIL + "LongOpenHashSet"), ACC_PRIVATE | ACC_FINAL, ACC_STATIC);
        method(mask, "applyVisible", "(Ljava/lang/Object;)V", ACC_PRIVATE, ACC_STATIC | ACC_ABSTRACT | ACC_NATIVE);
        var sync = method(mask, "sync", "(Ljava/lang/Object;)V", ACC_PUBLIC, ACC_STATIC | ACC_ABSTRACT | ACC_NATIVE);
        require(calls(sync, mask.name, "applyVisible", "(Ljava/lang/Object;)V"), "Roxy sync no longer applies the boundary mask through applyVisible");

        // Only remove the stock, incompatible Voxy return handler, never an updated handler or a mixin with other work.
        var callback = readClass(zip, STOCK_CALLBACK);
        String legacy = "(" + type(SODIUM + "chunk/terrain/TerrainRenderPass") + type(VIEWPORT)
                + "Lnet/rasanovum/roxy/fog/RoxyFogParameters;" + type(MATRICES)
                + "DDDLnet/minecraft/class_12137;Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V";
        var handler = method(callback, "voxy$injectRender", legacy, ACC_PRIVATE, ACC_STATIC);
        var annotation = annotation(handler.visibleAnnotations, INJECT);
        Object at = value(annotation, "at");
        require(targets(callback, PIPELINE) && callback.fields.isEmpty() && callback.interfaces.isEmpty()
                        && callback.methods.size() == 2 && callback.methods.stream().anyMatch(m -> m.name.equals("<init>"))
                        && List.of("renderFrame").equals(value(annotation, "method"))
                        && at instanceof List<?> points && points.size() == 1 && points.getFirst() instanceof AnnotationNode point
                        && AT.equals(point.desc) && "RETURN".equals(value(point, "value"))
                        && calls(handler, voxyRender, "renderOpaque", "(" + viewport + ")V"),
                "unexpected Voxy render proxy; not replacing its stock callback");
    }

    static JsonObject json(InputStream in, String name) throws IOException {
        try {
            return JsonParser.parseString(new String(readLimited(in, 256 * 1024, name), StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (JsonParseException | IllegalStateException ex) {
            throw new IOException("invalid JSON: " + name, ex);
        }
    }

    private static ClassNode readClass(ZipFile zip, String name) throws IOException {
        var entry = zip.getEntry(name + ".class");
        require(entry != null && !entry.isDirectory(), "missing class " + name);
        try (var in = zip.getInputStream(entry)) {
            return readClass(in, name);
        }
    }

    private static ClassNode readClass(InputStream in, String name) throws IOException {
        try {
            var cls = new ClassNode(ASM9);
            new ClassReader(readLimited(in, 4 * 1024 * 1024, name)).accept(cls, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            require(name.equals(cls.name), "wrong class for " + name);
            return cls;
        } catch (IllegalArgumentException | IndexOutOfBoundsException ex) {
            throw new IOException("invalid class " + name, ex);
        }
    }

    private static byte[] readLimited(InputStream in, int limit, String name) throws IOException {
        var bytes = in.readNBytes(limit + 1);
        require(bytes.length <= limit, "unexpected size for " + name);
        return bytes;
    }

    private static MethodNode method(ClassNode cls, String name, String desc, int required, int forbidden) throws IOException {
        return cls.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)
                        && (m.access & required) == required && (m.access & forbidden) == 0).findFirst()
                .orElseThrow(() -> new IOException("missing method contract " + cls.name + "." + name + desc));
    }

    private static void field(ClassNode cls, String name, String desc, int required, int forbidden) throws IOException {
        require(cls.fields.stream().anyMatch(f -> f.name.equals(name) && f.desc.equals(desc)
                        && (f.access & required) == required && (f.access & forbidden) == 0),
                "missing field contract " + cls.name + "." + name + ":" + desc);
    }

    private static boolean calls(MethodNode method, String owner, String name, String desc) {
        for (var insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name) && call.desc.equals(desc)) return true;
        }
        return false;
    }

    private static boolean targets(ClassNode cls, String target) {
        var mixin = annotation(cls.invisibleAnnotations, MIXIN);
        return List.of(Type.getObjectType(target)).equals(value(mixin, "value"))
                || List.of(target.replace('/', '.')).equals(value(mixin, "targets"));
    }

    private static AnnotationNode annotation(List<AnnotationNode> annotations, String type) {
        if (annotations != null) for (var a : annotations) if (a.desc.equals(type)) return a;
        return null;
    }

    private static Object value(AnnotationNode annotation, String key) {
        if (annotation != null && annotation.values != null) {
            for (int i = 0; i < annotation.values.size(); i += 2) {
                if (annotation.values.get(i).equals(key)) return annotation.values.get(i + 1);
            }
        }
        return null;
    }

    private static String type(String internalName) { return "L" + internalName + ";"; }

    private static void require(boolean present, String message) throws IOException {
        if (!present) throw new IOException(message);
    }
}
