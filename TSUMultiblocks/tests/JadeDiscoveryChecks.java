package su.tactics.multiblocks.tests;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;

/** Simulate dedicated-side plugin discovery without starting Minecraft. */
public final class JadeDiscoveryChecks {
    public static void main(String[] args) throws Exception {
        URL[] paths = new URL[args.length];
        for (int i = 0; i < args.length; i++) paths[i] = Path.of(args[i]).toUri().toURL();
        try (var loader = new URLClassLoader(paths, ClassLoader.getPlatformClassLoader()) {
            @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("net.minecraft.client.") || name.startsWith("com.mojang.blaze3d."))
                    throw new AssertionError("Client class during Jade discovery: " + name);
                return super.loadClass(name, resolve);
            }
        }) {
            var plugin = loader.loadClass("su.tactics.multiblocks.client.JadePlugin");
            var instance = plugin.getConstructor().newInstance();
            var common = loader.loadClass("snownee.jade.api.IWailaCommonRegistration");
            plugin.getMethod("register", common).invoke(instance, (Object) null);
        }
        System.out.println("PASS: Jade discovery and common registration without client classes");
    }
}
