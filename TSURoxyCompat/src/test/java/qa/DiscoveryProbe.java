package qa;

import cpw.mods.cl.ModularURLHandler;
import cpw.mods.jarhandling.JarContents;
import java.net.URL;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.ServiceLoader;
import java.util.zip.ZipFile;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.fml.loading.VersionInfo;
import net.neoforged.neoforgespi.locating.IModFileReader;
import net.neoforged.neoforgespi.locating.ModFileDiscoveryAttributes;

/** Runs the packaged SERVICE reader and official Roxy in a named module layer, without a game JVM. */
public final class DiscoveryProbe {
    private static final String MIXIN_CONFIG = "tsu-roxy-compat.mixins.json";
    private static final String STOCK_READER = "net.rasanovum.roxy.loader.RoxyFabricModReader";

    public static void main(String[] args) throws Exception {
        Path gameDir = Path.of(args[0]);
        Path voxy = Path.of(args[1]);
        Path sodium = Path.of(args[2]);
        String sodiumEntry = args[3];
        Path acedium = Path.of(args[4]);
        String mode = args[5];
        ModularURLHandler.initFrom(ModuleLayer.boot());
        URL.setURLStreamHandlerFactory(ModularURLHandler.INSTANCE);
        FMLPaths.loadAbsolutePaths(gameDir);
        var versions = FMLLoader.class.getDeclaredField("versionInfo");
        versions.setAccessible(true);
        versions.set(null, new VersionInfo(args[6], args[7], "1.21.1", "20240808.144430"));
        var dist = FMLLoader.class.getDeclaredField("dist");
        dist.setAccessible(true);
        dist.set(null, Dist.CLIENT);

        var readers = ServiceLoader.load(ModuleLayer.boot(), IModFileReader.class).stream().toList();
        var compat = readers.stream().filter(p -> p.type().getName().equals("lab.craftoria.roxycompat.spi.CompatReader"))
                .findFirst().orElseThrow().get();
        var roxy = readers.stream().filter(p -> p.type().getName().equals(STOCK_READER)).findFirst().orElseThrow().get();
        check(compat.getPriority() > roxy.getPriority(), "Compat runs before stock reader");
        var mods = FMLPaths.MODSDIR.get();
        var source = Files.copy(voxy, mods.resolve("voxy.jar"));
        var sodiumCopy = Files.copy(sodium, mods.resolve("sodium.jar"));
        if (!mode.equals("absent")) Files.copy(acedium, mods.resolve("acedium.jar"));
        var attrs = ModFileDiscoveryAttributes.DEFAULT;
        try (var outer = JarContents.of(sodiumCopy);
             var jar = JarContents.of(Path.of(outer.findFile(sodiumEntry).orElseThrow()))) {
            check(compat.read(jar, attrs) == null, "nested Sodium is left to FML");
        }
        try (var jar = JarContents.of(source)) {
            check(mods.equals(jar.getPrimaryPath().toAbsolutePath().normalize().getParent()), "raw Voxy is a top-level mods JAR");
            check(jar.findFile("me/cortex/voxy/client/mixin/nvidium/MixinRenderPipeline.class").isPresent()
                    && jar.findFile("META-INF/neoforge.mods.toml").isEmpty(), "raw Voxy is the Fabric input, not a remap");
            try (var fabric = jar.findFile("fabric.mod.json").orElseThrow().toURL().openStream()) {
                check(fabric.read() != -1, "stock reader can open the union URL");
            }
            var result = compat.read(jar, attrs.withReader(compat));
            switch (mode) {
                case "patched" -> {
                    check(result != null, "Compat returns a Voxy mod file");
                    check(result.getDiscoveryAttributes().reader() == compat,
                            "Compat returns a patched mod file (reader: " + result.getDiscoveryAttributes().reader() + ")");
                    checkOutput(result, true, null);
                }
                case "absent" -> {
                    check(result == null, "no Acedium: Compat declines discovery");
                    checkOutput(roxy.read(jar, attrs.withReader(roxy)), false, gameDir.getParent().resolve("stock-remap.jar"));
                }
                case "fallback" -> {
                    check(result != null && result.getDiscoveryAttributes().reader().getClass() == roxy.getClass(),
                            "changed Voxy contract: Compat returns the stock result to FML");
                    checkOutput(result, false, null);
                }
                default -> throw new AssertionError("unknown test mode: " + mode);
            }
        }
    }

    private static void checkOutput(net.neoforged.neoforgespi.locating.IModFile file, boolean patched, Path capture) throws Exception {
        check(file != null, "FML created a Voxy mod file");
        try (var zip = new ZipFile(file.getFilePath().toFile())) {
            check(file.getModInfos().size() == 1 && file.getModInfos().getFirst().getModId().equals("voxy"), "real FML recognizes Voxy");
            check((zip.getEntry(MIXIN_CONFIG) != null) == patched, "only the patched remap includes the addon Mixin config");
            try (var in = zip.getInputStream(zip.getEntry("client.voxy.mixins.json"))) {
                String config = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                check(config.contains("nvidium.MixinRenderPipeline") != patched, "stock callback survives only in the stock remap");
            }
            for (String name : new String[]{"AcediumFrameMixin", "BoundaryMaskMixin", "ResidentSectionsAccess"}) {
                check((zip.getEntry("lab/craftoria/roxycompat/mixin/" + name + ".class") != null) == patched,
                        "Mixin payload: " + name);
            }
            // Derived from the pinned upstream Roxy/Voxy inputs. Test scratch only, not for shipping.
            if (capture != null) Files.copy(file.getFilePath(), capture);
        } finally {
            file.getSecureJar().close();
        }
    }

    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
        System.out.println("PASS " + message);
    }
}
