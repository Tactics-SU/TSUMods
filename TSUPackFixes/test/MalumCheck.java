package su.tactics.tsufixes.nc;

import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.*;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.service.MixinService;

/** Execute original and transformed ctor/resize with recording stand-ins for the window and GPU. */
public final class MalumCheck extends ClassLoader {
    private static final String RENDERER = "com/sammy/malum/client/renderer/renderpass/ParallelWorldRenderer";
    private static final String PIPE = "com/mojang/blaze3d/pipeline/";
    public static final class Window {
        static int width, height;
        public static boolean ON_OSX = true;
        public static Window getInstance() { return new Window(); }
        public Window getWindow() { return this; }
        public int getWidth() { return width; }
        public int getHeight() { return height; }
    }
    public static final class Target {
        int w, h;
        public Target(int x, int y, boolean depth, boolean mac) {
            if (!depth || !mac) throw new AssertionError();
            resize(x, y, mac);
        }
        public void resize(int x, int y, boolean mac) { w = x; h = y; }
    }
    private Class<?> fixture(byte[] bytes) {
        var node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG);
        node.methods.removeIf(m -> !Set.of("<init>", "resize", "getTarget").contains(m.name) && !m.name.contains("tsu$"));
        node.fields.removeIf(f -> !Set.of("target", "INSTANCE").contains(f.name));
        var out = new ClassWriter(0);
        node.accept(new ClassRemapper(out, new SimpleRemapper(Map.of(node.superName, "java/lang/Object",
            "net/minecraft/client/Minecraft", Type.getInternalName(Window.class),
            "com/mojang/blaze3d/platform/Window", Type.getInternalName(Window.class),
            PIPE + "RenderTarget", Type.getInternalName(Target.class), PIPE + "TextureTarget", Type.getInternalName(Target.class)))));
        var data = out.toByteArray();
        return defineClass(null, data, 0, data.length);
    }
    private static void check(Class<?> type, int w, int h, int x, int y) throws Exception {
        Window.width = w; Window.height = h;
        var renderer = type.getConstructor().newInstance();
        var target = (Target) type.getMethod("getTarget").invoke(renderer);
        if (target.w != x || target.h != y) throw new AssertionError(target.w + "x" + target.h);
        type.getMethod("resize", int.class, int.class).invoke(renderer, 1920, 1080);
        if (target.w != 1920 || target.h != 1080) throw new AssertionError("restore");
    }
    public static void main(String[] args) throws Exception {
        MixinBootstrap.init();
        var env = MixinEnvironment.getDefaultEnvironment();
        env.setSide(args[0].equals("server") ? MixinEnvironment.Side.SERVER : MixinEnvironment.Side.CLIENT);
        var tr = ((MixinSmoke.Service) MixinService.getService()).transformer();
        Mixins.addConfiguration("tsufixes.malum.mixins.json");
        try (var in = MalumCheck.class.getResourceAsStream("/" + RENDERER + ".class")) {
            if (args[0].equals("absent")) {
                if (in != null) throw new AssertionError();
                String name = "su.tactics.tsufixes.nc.ManualFluids";
                byte[] original = MalumCheck.class.getResourceAsStream("/" + name.replace('.', '/') + ".class").readAllBytes();
                if (!Arrays.equals(original, tr.transformClass(env, name, original))) throw new AssertionError();
            } else {
                byte[] original = in.readAllBytes();
                var result = tr.transformClass(env, RENDERER.replace('/', '.'), original);
                if (args[0].equals("server")) {
                    if (!Arrays.equals(original, result)) throw new AssertionError();
                } else {
                    check(new MalumCheck().fixture(original), 1, 1, 0, 0);
                    var patched = new MalumCheck().fixture(result);
                    check(patched, 1, 1, 1, 1);
                    check(patched, 1, 721, 1, 360);
                    check(patched, 1281, 1, 640, 1);
                    check(patched, 1921, 1081, 960, 540);
                }
            }
        }
        System.out.println("PASS Malum: " + args[0]);
    }
}
