package su.tactics.creative;

import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod("tsucreative")
public final class Creative {
    public Creative(IEventBus bus) {
        var tabs = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, "tsucreative");
        tabs.register("tactics_su", () -> {
            var participants = new HashMap<String,Object>();
            for (var mod : ModList.get().getMods()) {
                var entries = mod.getModProperties().get("tsucreative");
                participants.put(mod.getModId(), entries);
            }
            var items = order(participants);
            return CreativeModeTab.builder().title(Component.literal("Tactics SU"))
                .icon(() -> Items.COMPASS.getDefaultInstance())
                .displayItems((params, out) -> {
                    for (var id : items) BuiltInRegistries.ITEM.getOptional(id)
                        .filter(item -> item != Items.AIR && item.isEnabled(params.enabledFeatures()))
                        .ifPresent(item -> out.accept(item));
                }).build();
        });
        tabs.register(bus);
    }

    // Only the known player items from the initial integration. A declaration supersedes the fallback.
    private static final Map<String,List<String>> LEGACY = Map.of(
        "tsuengineering",List.of("engineering:casing","engineering:item_port","engineering:shaft_drive",
            "engineering:data_port","engineering:data_cable","engineering:cable_clip","engineering:junction"),
        "tsuwrench",List.of("engineering:wrench"));

    private static final List<String> GROUPS = List.of("research","engineering","geology","arms","ecology","other");

    static List<ResourceLocation> order(Map<String,Object> participants) {
        var groups = new TreeMap<Integer,List<ResourceLocation>>();
        new TreeMap<>(participants).forEach((owner, value) -> {
            Object declared = value != null ? value : LEGACY.get(owner);
            if (!(declared instanceof List<?> entries)) return;
            for (var entry : entries) {
                if (!(entry instanceof String s)) continue;
                int colon = s.indexOf(':');
                if (colon < 1) continue;
                int group = GROUPS.indexOf(s.substring(0,colon));
                var id = ResourceLocation.tryBuild(owner,s.substring(colon+1));
                if (group >= 0 && id != null && !id.getPath().isEmpty())
                    groups.computeIfAbsent(group,k -> new ArrayList<>()).add(id);
            }
        });
        return groups.values().stream().flatMap(List::stream).distinct().toList();
    }
}
