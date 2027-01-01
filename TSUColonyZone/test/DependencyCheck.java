package su.tactics.tsucolonyzone;

import com.electronwill.nightconfig.toml.TomlParser;
import java.io.InputStreamReader;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.BusBuilder;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.event.IModBusEvent;
import net.neoforged.fml.loading.moddiscovery.ModInfo;
import net.neoforged.fml.loading.moddiscovery.NightConfigWrapper;
import net.neoforged.neoforgespi.language.IConfigurable;
import net.neoforged.neoforgespi.language.IModInfo;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import su.tactics.tsuwrench.api.v1.RegisterPickupAdaptersV1;

/** Offline: run each case in a fresh JVM with the candidate and only the selected runtime Wrench. */
public final class DependencyCheck {
    public static void main(String[] args) throws Exception {
        checkManifest();
        var mods = ModList.of(List.of(), List.of());
        // Supply presence only. No ModContainer/version is available to the integration.
        var index = ModList.class.getDeclaredField("indexedMods");
        index.setAccessible(true);
        index.set(mods, args[0].equals("absent") ? Map.of() : Collections.singletonMap("tsuwrench", null));
        switch (args[0]) {
            case "absent", "incompatible" -> WrenchCompat.installIfSupported((IEventBus) Proxy.newProxyInstance(
                    DependencyCheck.class.getClassLoader(), new Class<?>[]{IEventBus.class},
                    (proxy, method, params) -> { throw new AssertionError("Unexpected mod bus call: " + method); }));
            case "compatible" -> Compatible.check();
            default -> throw new IllegalArgumentException("absent | incompatible | compatible");
        }
        System.out.println("DependencyCheck: MineColonies required/BOTH/unbounded, Wrench " + args[0] + " PASS");
    }

    private static void checkManifest() throws Exception {
        var location = WrenchCompat.class.getProtectionDomain().getCodeSource().getLocation();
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
    }

    private static final class Compatible {
        static void check() {
            var bus = BusBuilder.builder().markerType(IModBusEvent.class).build();
            WrenchCompat.installIfSupported(bus);
            var calls = new ArrayList<String>();
            bus.post(new RegisterPickupAdaptersV1((block, adapter) -> { throw new AssertionError(block); },
                    (ResourceLocation block, ResourceLocation item) -> calls.add(block + " -> " + item)));
            if (!calls.equals(List.of("tsucolonyzone:sign -> tsucolonyzone:sign",
                    "tsucolonyzone:wall_sign -> tsucolonyzone:sign"))) throw new AssertionError(calls);
        }
    }
}
