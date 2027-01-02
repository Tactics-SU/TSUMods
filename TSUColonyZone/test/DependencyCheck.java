package su.tactics.tsucolonyzone;

import com.electronwill.nightconfig.toml.TomlParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipFile;
import net.neoforged.fml.loading.moddiscovery.ModInfo;
import net.neoforged.fml.loading.moddiscovery.NightConfigWrapper;
import net.neoforged.neoforgespi.language.IConfigurable;
import net.neoforged.neoforgespi.language.IModInfo;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;

public final class DependencyCheck {
    public static void main(String[] args) throws Exception {
        var location = TSUColonyZone.class.getProtectionDomain().getCodeSource().getLocation();
        try (var jar = new ZipFile(new java.io.File(location.toURI()));
             var in = jar.getInputStream(jar.getEntry("META-INF/neoforge.mods.toml"))) {
            var config = new NightConfigWrapper(new TomlParser().parse(new InputStreamReader(in, StandardCharsets.UTF_8)));
            var deps = config.getConfigList("dependencies", "tsucolonyzone");
            if (deps.size() != 3) throw new AssertionError("Unexpected dependencies");
            var mc = deps.stream().filter(d -> d.getConfigElement("modId").orElseThrow().equals("minecolonies"))
                    .findFirst().orElseThrow();
            // Use the pinned FML dependency parser, not a local interpretation of versionRange.
            var ctor = Class.forName(ModInfo.class.getName() + "$ModVersion")
                    .getDeclaredConstructor(ModInfo.class, IModInfo.class, IConfigurable.class);
            ctor.setAccessible(true);
            var dep = (IModInfo.ModVersion) ctor.newInstance(null, null, mc);
            if (dep.getType() != IModInfo.DependencyType.REQUIRED || dep.getSide() != IModInfo.DependencySide.BOTH
                    || dep.getOrdering() != IModInfo.Ordering.AFTER || !dep.getVersionRange().equals(IModInfo.UNBOUNDED))
                throw new AssertionError("MineColonies dependency contract");
            for (String v : List.of("1.1.1419-1.21.1", "1.1.1420-1.21.1", "1.1.1421-1.21.1")) {
                if (!dep.getVersionRange().containsVersion(new DefaultArtifactVersion(v))) throw new AssertionError(v);
            }
        }
        System.out.println("DependencyCheck: MineColonies required/BOTH/unbounded PASS");
    }
}
