package lab.craftoria.roxycompat.spi;

import com.google.gson.JsonArray;
import cpw.mods.jarhandling.JarContents;
import cpw.mods.niofs.union.UnionFileSystem;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.ServiceLoader;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.fml.loading.moddiscovery.readers.JarModsDotTomlModFileReader;
import net.neoforged.neoforgespi.locating.IModFile;
import net.neoforged.neoforgespi.locating.IModFileReader;
import net.neoforged.neoforgespi.locating.ModFileDiscoveryAttributes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** A service-layer reader, not a game-layer mod. It never writes to the mods directory. */
public final class CompatReader implements IModFileReader {
    private static final Logger LOG = LoggerFactory.getLogger("TSU Roxy Compat");
    private static final String STOCK_READER = "net.rasanovum.roxy.loader.RoxyFabricModReader";
    private static final String CONFIG = "tsu-roxy-compat.mixins.json";
    private static final String CLIENT = "client.voxy.mixins.json";
    private static final String TOML = "META-INF/neoforge.mods.toml";
    private static final String MIXIN_PACKAGE = "lab/craftoria/roxycompat/mixin/";
    private static final String[] MIXINS = {"AcediumFrameMixin", "BoundaryMaskMixin", "ResidentSectionsAccess"};

    @Override public int getPriority() { return 1001; } // Stock Roxy 0.4.2.1 is 1000.

    @Override
    public IModFile read(JarContents jar, ModFileDiscoveryAttributes attrs) {
        if (FMLLoader.getDist() == Dist.DEDICATED_SERVER) return null;
        var versions = FMLLoader.versionInfo(); // null only in an isolated reader harness
        if (versions != null) {
            String neo = versions.neoForgeVersion();
            if (!"1.21.1".equals(versions.mcVersion()) || neo == null
                    || !neo.matches("21\\.1\\.[1-9][0-9]{2,8}")
                    || Integer.parseInt(neo.substring(5)) < 249) return null;
        }
        var primary = jar.getPrimaryPath();
        var mods = FMLPaths.MODSDIR.get();
        if (mods == null || primary.getFileSystem() != mods.getFileSystem()) return null;
        var raw = primary.toAbsolutePath().normalize();
        if (!mods.equals(raw.getParent()) || !Files.isRegularFile(raw)
                || jar.findFile(RenderContracts.STOCK_CALLBACK + ".class").isEmpty()
                || jar.findFile(TOML).isPresent()) return null;

        ServiceLoader.Provider<IModFileReader> provider;
        try {
            if (!RenderContracts.checkCompanions(mods)) {
                LOG.debug("Acedium absent; leaving stock Roxy discovery alone");
                return null;
            }
            var providers = ServiceLoader.load(getClass().getModule().getLayer(), IModFileReader.class).stream()
                    .filter(p -> p.type().getName().equals(STOCK_READER)).toList();
            if (providers.size() != 1) throw new IOException("expected exactly one Roxy SERVICE reader");
            provider = providers.getFirst();
            RenderContracts.checkRoxy(sourcePath(provider.type()));
        } catch (IOException e) {
            LOG.warn("Not activating: {}; leaving stock Roxy discovery alone", e.getMessage());
            return null;
        }

        var stock = provider.get();
        var delegated = stock.read(jar, attrs.withReader(stock));
        if (delegated == null) return null;
        IModFile patched;
        try {
            patched = repack(delegated.getFilePath(), attrs);
        } catch (IOException e) {
            LOG.warn("Not activating: {}; using the stock Roxy remap", e.getMessage());
            return delegated; // FML owns this result now; no second invocation of the stock reader.
        } catch (RuntimeException | Error failure) {
            try {
                delegated.getSecureJar().close();
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
        try {
            delegated.getSecureJar().close();
        } catch (IOException e) {
            // Repack imports no handles from the original SecureJar.
            LOG.warn("Could not close the stock Roxy remap after preparing the replacement", e);
        }
        LOG.info("TSU Roxy Compat: selected Acedium callback and resident-minus-hidden mask for Voxy (0.1.3)");
        return patched;
    }

    private static Path sourcePath(Class<?> service) throws IOException {
        try {
            var codeSource = service.getProtectionDomain().getCodeSource();
            if (codeSource == null) throw new IOException("No Roxy reader origin");
            Path p = Path.of(codeSource.getLocation().toURI());
            return p.getFileSystem() instanceof UnionFileSystem union ? union.getPrimaryPath() : p;
        } catch (java.net.URISyntaxException | IllegalArgumentException e) {
            throw new IOException("Cannot identify Roxy reader origin", e);
        }
    }

    private IModFile repack(Path remapped, ModFileDiscoveryAttributes attrs) throws IOException {
        Path output = Files.createTempFile("tsu-roxy-voxy-", ".jar");
        output.toFile().deleteOnExit();
        try {
            try (var src = new ZipFile(remapped.toFile()); var dst = new ZipOutputStream(Files.newOutputStream(output))) {
                if (src.getEntry(CLIENT) == null || src.getEntry(TOML) == null) throw new IOException("Missing remapped Voxy metadata");
                RenderContracts.checkRemapped(src);
                for (var entries = src.entries(); entries.hasMoreElements();) {
                    var entry = entries.nextElement();
                    String name = entry.getName();
                    String upper = name.toUpperCase(Locale.ROOT);
                    if (upper.startsWith("META-INF/") && (upper.endsWith(".SF") || upper.endsWith(".RSA")
                            || upper.endsWith(".DSA") || upper.endsWith(".EC"))) throw new IOException("Unexpected signed remap");
                    try (var data = src.getInputStream(entry)) {
                        dst.putNextEntry(new ZipEntry(name));
                        switch (name) {
                            case CLIENT -> dst.write(withoutStockCallback(data));
                            case TOML -> {
                                data.transferTo(dst);
                                dst.write(("\n[[mixins]]\nconfig = \"" + CONFIG + "\"\n").getBytes(StandardCharsets.UTF_8));
                            }
                            default -> data.transferTo(dst);
                        }
                        dst.closeEntry();
                    }
                }
                add(dst, CONFIG, CONFIG);
                for (String mixin : MIXINS) add(dst, MIXIN_PACKAGE + mixin + ".class", "game/" + mixin + ".bin");
                add(dst, "lab/craftoria/roxycompat/client/ResidentMask.class", "game/ResidentMask.bin");
            }
            var rewritten = JarContents.of(output);
            try {
                var result = JarModsDotTomlModFileReader.createModFile(rewritten, attrs.withReader(this));
                if (result == null || result.getModInfos().size() != 1 || !result.getModInfos().getFirst().getModId().equals("voxy")) {
                    throw new IOException("Expected exactly one Voxy mod in generated metadata");
                }
                return result; // FML owns the accepted JarContents.
            } catch (IOException | RuntimeException e) {
                try { rewritten.close(); } catch (IOException cleanup) { e.addSuppressed(cleanup); }
                throw e;
            }
        } catch (IOException | RuntimeException e) {
            try { Files.deleteIfExists(output); } catch (IOException cleanup) { e.addSuppressed(cleanup); }
            throw e;
        }
    }

    static byte[] withoutStockCallback(java.io.InputStream json) throws IOException {
        var config = RenderContracts.json(json, CLIENT);
        var pkg = config.get("package");
        var client = config.get("client");
        if (pkg == null || !pkg.isJsonPrimitive() || !pkg.getAsString().equals("me.cortex.voxy.client.mixin")
                || client == null || !client.isJsonArray()) throw new IOException("Unexpected Voxy mixin config");
        var retained = new JsonArray();
        int removed = 0;
        for (var mixin : client.getAsJsonArray()) {
            if (!mixin.isJsonPrimitive() || !mixin.getAsJsonPrimitive().isString()) throw new IOException("Invalid Voxy client mixin entry");
            if (mixin.getAsString().equals("nvidium.MixinRenderPipeline")) removed++;
            else retained.add(mixin);
        }
        if (removed != 1) throw new IOException("Expected exactly one incompatible Voxy callback");
        config.add("client", retained);
        return config.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void add(ZipOutputStream dst, String name, String resource) throws IOException {
        try (var in = CompatReader.class.getResourceAsStream("/" + resource)) {
            if (in == null) throw new IOException("Missing bundled addon resource " + resource);
            dst.putNextEntry(new ZipEntry(name));
            in.transferTo(dst);
            dst.closeEntry();
        }
    }
}
