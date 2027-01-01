package su.tactics.colonyloading.client;

import com.ldtteam.blockui.controls.Button;
import com.ldtteam.blockui.controls.Text;
import com.minecolonies.core.client.gui.townhall.AbstractWindowTownHall;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import su.tactics.colonyloading.Network;

public final class LoadingPage extends AbstractWindowTownHall {
    private final BuildingTownHall.View hall;
    private final long window = ThreadLocalRandom.current().nextLong();
    private Network.Snapshot current;
    private int age;
    private int lastReply;

    public LoadingPage(BuildingTownHall.View hall) {
        super(hall,"tsucl_loading.xml");
        this.hall = hall;
        registerButton("tsucl_toggle", () -> {
            if (current != null && current.editable()) request(current.enabled() ? "off" : "on");
        });
        registerButton("tsucl_rank", () -> {
            if (current == null || current.choices().isEmpty()) return;
            var ranks = current.choices();
            request(ranks.get((ranks.indexOf(current.minimum()) + 1) % ranks.size()));
        });
        button("toggle").setEnabled(false);
        button("rank").setEnabled(false);
    }

    @Override protected String getWindowId() { return "tsucl"; }
    private void request(String action) {
        var colony = hall.getColony();
        PacketDistributor.sendToServer(new Network.Request(window, colony.getDimension().location(), colony.getID(),
            hall.getID(), current == null ? 0 : current.revision(), action));
    }
    private static Component tr(String key, Object... args) { return Component.translatable("tsucl."+key,args); }
    private static Component limit(int n) { return n == 0 ? tr("unlimited") : Component.literal(Integer.toString(n)); }
    private Button button(String id) { return findPaneOfTypeByID("tsucl_"+id,Button.class); }
    private void line(String id, Component value) { findPaneOfTypeByID("tsucl_"+id,Text.class).setText(value); }

    @Override public void onOpened() { super.onOpened(); request("query"); }
    @Override public void onUpdate() {
        super.onUpdate();
        if (++age % 20 == 0) request("query");
        var s = Network.latest;
        if (s != null && s.window()==window && current != s) {
            current = s;
            lastReply = age;
            button("toggle").setEnabled(s.editable());
            button("toggle").setText(tr(s.enabled()?"on":"off"));
            button("rank").setEnabled(s.choices().size()>1 || (!s.choices().isEmpty() && !s.choices().contains(s.minimum())));
            button("rank").setText(tr("rank."+s.minimum()));
            line("status",tr("state."+s.status()));
            line("reason",s.reason().isEmpty() ? Component.empty() : tr("reason."+s.reason()));
            line("count",tr("count",s.territory()));
            line("coverage",Component.literal(s.requested()+" / "+s.covered()+" / "+s.ready()));
            line("online",tr("online",s.online()));
            line("local",limit(s.local()));
            line("global",limit(s.global()));
            line("level",tr("level",s.level()));
        }
        if (age-lastReply > 60) {
            button("toggle").setEnabled(false);
            button("rank").setEnabled(false);
            line("status",tr("unavailable"));
        }
    }
}
