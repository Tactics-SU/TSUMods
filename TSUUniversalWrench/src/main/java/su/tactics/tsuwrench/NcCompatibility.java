package su.tactics.tsuwrench;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Path;
import java.util.zip.ZipFile;
import net.neoforged.fml.loading.LoadingModList;
import org.slf4j.Logger;

/** A single decision for the adapter and its drop hook. Does not load optional classes. */
public final class NcCompatibility {
    private static final Logger LOG = LogUtils.getLogger();
    private static Boolean enabled;

    public static synchronized boolean enabled() {
        if (enabled != null) return enabled;
        var mods = LoadingModList.get();
        // Do not change the answer after mixin selection, even if discovery finishes later.
        if (mods == null) {
            LOG.warn("TSU Wrench NC adapter disabled: FML discovery unavailable");
            return enabled = false;
        }
        var nc = mods.getModFileById("nuclearcraft");
        if (nc == null) return enabled = false;
        var fixes = mods.getModFileById("tsufixes");
        try {
            NcMachineContract.verify(MachineBytecode.fromPaths(nc.getFile()::findResource));
            MachinePlatformContract.blockItem(MachinePlatformContract.discovered(mods));
            if (fixes != null) FixesOwnership.verify(fixes.getFile().getFilePath());
            return enabled = true;
        } catch (IOException | RuntimeException e) {
            LOG.warn("TSU Wrench NC adapter disabled: {}", e.toString());
            return enabled = false;
        }
    }

    /** Offline entry: the NC and ownership portions of the decision (platform checked separately). */
    static boolean verified(Path nc, Path fixes) throws IOException {
        try (var jar = new ZipFile(nc.toFile())) {
            NcMachineContract.verify(MachineBytecode.fromZip(jar));
            if (fixes != null) FixesOwnership.verify(fixes);
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private NcCompatibility() {}
}
