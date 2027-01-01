package su.tactics.tsuwrench;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Path;
import net.neoforged.fml.loading.LoadingModList;
import org.slf4j.Logger;

/** Decided at mixin selection, shared by every industrial adapter/hook; no optional classes. */
public final class IndustrialCompatibility {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String MI = "modern_industrialization";
    private static final String EI = "extended_industrialization";
    private static final String TWEAKS = "mi_tweaks";
    private static final Gates OFF = new Gates(false, false, false);
    record Gates(boolean mi, boolean ei, boolean tweaks) {}
    record Peer(Path archive, MachineBytecode classes) {}
    private static Gates gates;

    private static synchronized Gates gates() {
        if (gates == null) {
            var mods = LoadingModList.get();
            if (mods == null) {
                LOG.warn("TSU Wrench industrial adapters disabled: FML discovery unavailable");
                return gates = OFF;
            }
            gates = evaluate(MachinePlatformContract.discovered(mods), peer(mods, MI), peer(mods, EI), peer(mods, TWEAKS));
        }
        return gates;
    }

    private static Peer peer(LoadingModList mods, String id) {
        var entry = mods.getModFileById(id);
        if (entry == null) return null;
        var file = entry.getFile();
        return new Peer(file.getFilePath(), MachineBytecode.fromPaths(file::findResource));
    }

    static Gates evaluate(MachineBytecode platform, Peer mi, Peer ei, Peer tweaks) {
        if (mi == null) return OFF;
        try {
            IndustrialMachineContract.verifyCore(mi.classes, platform);
            // An installed add-on can invalidate MI's hooks even if none of its own IDs is enabled.
            sharedOverlay(EI, ei);
            sharedOverlay(TWEAKS, tweaks);
        } catch (IOException | RuntimeException e) {
            LOG.warn("TSU Wrench industrial adapters disabled: {}", e.toString());
            return OFF;
        }
        return new Gates(true, ownMachines(EI, ei, mi.classes), ownMachines(TWEAKS, tweaks, mi.classes));
    }

    private static void sharedOverlay(String id, Peer peer) throws IOException {
        if (peer == null) return;
        try {
            IndustrialOverlayContract.verify(peer.archive);
        } catch (IOException | RuntimeException e) {
            throw new IOException(id + " modifies or obscures the shared MI contract: " + e, e);
        }
    }

    private static boolean ownMachines(String id, Peer peer, MachineBytecode mi) {
        if (peer == null) return false;
        try {
            IndustrialMachineContract.verifyAddon(id, peer.classes, mi);
            return true;
        } catch (IOException | RuntimeException e) {
            LOG.warn("TSU Wrench skips {} adapter: {}", id, e.toString());
            return false;
        }
    }

    public static boolean mi() { return gates().mi; }
    public static boolean ei() { return gates().ei; }
    public static boolean tweaks() { return gates().tweaks; }
    private IndustrialCompatibility() {}
}
