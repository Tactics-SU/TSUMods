package lab.craftoria.roxycompat.spi;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import lab.craftoria.roxycompat.client.ResidentMask;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarFile;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

public final class ContractProbe {
    public static void main(String[] args) throws Exception {
        Path work = Path.of(args[0]);
        Path acedium = Path.of(args[1]);
        Path sodium13 = Path.of(args[2]);
        Path sodium15 = Path.of(args[3]);
        Path roxy = Path.of(args[4]);
        Path remapped = Path.of(args[5]);
        Path rawVoxy = Path.of(args[6]);

        var old = Files.createDirectory(work.resolve("old"));
        Files.copy(acedium, old.resolve("acedium.jar"));
        Files.copy(sodium13, old.resolve("sodium.jar"));
        check(RenderContracts.checkCompanions(old), "original contracts, renamed outer Sodium JAR");

        var changed = Files.createDirectory(work.resolve("changed"));
        repack(acedium, changed.resolve("acedium.jar"), null, null);
        repack(sodium15, changed.resolve("renderer.jar"), null, null);
        check(RenderContracts.checkCompanions(changed), "repacked Acedium and Sodium 0.8.15");
        var repackedRoxy = work.resolve("roxy-repacked.jar");
        repack(roxy, repackedRoxy, null, null);
        RenderContracts.checkRoxy(repackedRoxy);
        var repackedVoxy = work.resolve("voxy-remap-repacked.jar");
        repack(remapped, repackedVoxy, null, null);
        try (var zip = new JarFile(repackedVoxy.toFile())) {
            RenderContracts.checkRemapped(zip);
            var config = zip.getJarEntry("client.voxy.mixins.json");
            try (var in = zip.getInputStream(config)) {
                var patched = RenderContracts.json(new ByteArrayInputStream(CompatReader.withoutStockCallback(in)), config.getName());
                try (var stock = zip.getInputStream(config)) {
                    var original = RenderContracts.json(stock, config.getName());
                    var list = original.getAsJsonArray("client");
                    check(list.remove(new com.google.gson.JsonPrimitive("nvidium.MixinRenderPipeline")), "stock handler exists");
                    check(original.equals(patched), "only the legacy Voxy callback is removed");
                }
            }
        }

        var noAcedium = Files.createDirectory(work.resolve("absent"));
        Files.copy(sodium15, noAcedium.resolve("sodium.jar"));
        check(!RenderContracts.checkCompanions(noAcedium), "missing optional Acedium");
        Files.copy(acedium, changed.resolve("acedium-second.jar"));
        rejects("more than one Acedium", () -> RenderContracts.checkCompanions(changed));
        Files.copy(sodium15, old.resolve("sodium-second.jar"));
        rejects("more than one Sodium", () -> RenderContracts.checkCompanions(old));

        var broken = Files.createDirectory(work.resolve("changed-abi"));
        repack(acedium, broken.resolve("acedium.jar"), "me/cortex/nvidium/RenderPipeline.class", "renderFrame");
        Files.copy(sodium15, broken.resolve("sodium.jar"));
        rejects("missing method contract me/cortex/nvidium/RenderPipeline.renderFrame", () -> RenderContracts.checkCompanions(broken));
        var brokenRoxy = work.resolve("roxy-changed-abi.jar");
        repack(roxy, brokenRoxy, "net/rasanovum/roxy/bridge/RoxyFramebufferBridge.class", "restoreFramebuffer");
        rejects(".restoreFramebuffer", () -> RenderContracts.checkRoxy(brokenRoxy));
        var changedVoxy = work.resolve("voxy-changed-callback.jar");
        repack(remapped, changedVoxy, RenderContracts.STOCK_CALLBACK + ".class", "voxy$injectRender");
        try (var zip = new JarFile(changedVoxy.toFile())) {
            rejects(".voxy$injectRender", () -> RenderContracts.checkRemapped(zip));
        }
        repack(rawVoxy, work.resolve("raw-voxy-changed-callback.jar"), RenderContracts.STOCK_CALLBACK + ".class", "voxy$injectRender");
        rejects("exactly one", () -> CompatReader.withoutStockCallback(new ByteArrayInputStream(
                "{\"package\":\"me.cortex.voxy.client.mixin\",\"client\":[]}".getBytes(StandardCharsets.UTF_8))));

        var resident = new Long2IntOpenHashMap();
        resident.put(1, 0);
        resident.put(2, 1);
        var visible = new LongOpenHashSet(new long[]{9});
        var hidden = new LongOpenHashSet(new long[]{2, 8});
        ResidentMask.fill(resident, hidden, visible);
        check(visible.size() == 1 && visible.contains(1), "resident minus hidden, old visibility cleared");
        resident.clear();
        ResidentMask.fill(resident, hidden, visible);
        check(visible.isEmpty(), "empty visibility replaces old state");
    }

    private static void repack(Path jar, Path output, String changedClass, String changedMethod) throws IOException {
        boolean changed = false;
        try (var zip = new JarFile(jar.toFile()); var out = new ZipOutputStream(Files.newOutputStream(output))) {
            out.setLevel(Deflater.NO_COMPRESSION);
            out.setComment("TSU QA repack, not for distribution");
            for (var entries = zip.entries(); entries.hasMoreElements();) {
                var entry = entries.nextElement();
                out.putNextEntry(new ZipEntry(entry.getName()));
                try (var in = zip.getInputStream(entry)) {
                    if (entry.getName().equals(changedClass)) {
                        var node = new ClassNode();
                        new ClassReader(in).accept(node, 0);
                        var method = node.methods.stream().filter(m -> m.name.equals(changedMethod)).findFirst().orElseThrow();
                        method.desc = "(I" + method.desc.substring(1); // intentionally wrong ABI; never load the fixture class
                        var writer = new ClassWriter(0);
                        node.accept(writer);
                        out.write(writer.toByteArray());
                        changed = true;
                    } else in.transferTo(out);
                }
                out.closeEntry();
            }
        }
        if (changedClass != null && !changed) throw new AssertionError("did not change " + changedClass);
        check(Files.mismatch(jar, output) != -1,
                "repacked bytes differ: " + output.getFileName());
    }

    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
        System.out.println("PASS " + message);
    }

    @FunctionalInterface
    private interface CheckedAction { void run() throws IOException; }

    private static void rejects(String text, CheckedAction action) throws IOException {
        try {
            action.run();
        } catch (IOException expected) {
            if (!expected.getMessage().contains(text)) throw expected;
            System.out.println("PASS rejected: " + expected.getMessage());
            return;
        }
        throw new AssertionError("unexpected acceptance: " + text);
    }
}
