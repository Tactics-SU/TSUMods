package su.tactics.tsuclaimsmap;

import dev.ftb.mods.ftbchunks.api.FTBChunksAPI;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import su.tactics.tsuclaimsmap.ClaimGeometry.Cell;
import su.tactics.tsuclaimsmap.ClaimLayer.TeamClaims;
import xyz.jpenilla.squaremap.api.Key;
import xyz.jpenilla.squaremap.api.LayerProvider;
import xyz.jpenilla.squaremap.api.MapWorld;
import xyz.jpenilla.squaremap.api.Registry;
import xyz.jpenilla.squaremap.api.Squaremap;
import xyz.jpenilla.squaremap.api.SquaremapProvider;

/** Only called on the server thread, except signal(). Never opens a Level or chunk. */
final class ClaimsBridge {
    private static final Key LAYER = Key.of(TSUClaimsMap.MOD_ID);
    private final RefreshSchedule schedule = new RefreshSchedule();
    private final boolean tombstone;
    private final Set<ResourceLocation> warnedConflicts = new HashSet<>();
    private Map<ResourceLocation, ClaimLayer> active = Map.of();
    private boolean waitingForManager;

    ClaimsBridge(boolean tombstone) {
        this.tombstone = tombstone;
    }

    void signal() {
        if (!tombstone) schedule.signal();
    }

    void tick() {
        schedule.advance();
        if (!schedule.inspectWorlds()) return;

        Squaremap map;
        try {
            map = SquaremapProvider.get();
        } catch (IllegalStateException notReady) {
            // Retry at the next world poll, including initial start while the API registers.
            if (schedule.snapshotDue()) schedule.reconciled();
            return;
        }
        boolean changedWorlds = syncRegistries(map);
        if (changedWorlds || schedule.snapshotDue() || waitingForManager) {
            waitingForManager = !tombstone && !active.isEmpty() && !publishClaims();
            schedule.reconciled();
        }
    }

    private boolean syncRegistries(Squaremap map) {
        Map<ResourceLocation, ClaimLayer> next = new HashMap<>();
        for (MapWorld world : map.mapWorlds()) {
            var id = world.identifier();
            var dimension = ResourceLocation.fromNamespaceAndPath(id.namespace(), id.value());
            Registry<LayerProvider> registry = world.layerRegistry();
            if (!registry.hasEntry(LAYER)) {
                ClaimLayer layer = new ClaimLayer();
                registry.register(LAYER, layer);
                next.put(dimension, layer);
                TSUClaimsMap.LOG.debug("Registered the TSUClaimsMap layer in {}", dimension);
            } else if (registry.get(LAYER) instanceof ClaimLayer layer) {
                // squaremap 1.3.2 preserves this provider across MapWorld replacements.
                if (tombstone) layer.publish(Map.of());
                next.put(dimension, layer);
            } else if (warnedConflicts.add(dimension)) {
                TSUClaimsMap.LOG.warn("TSUClaimsMap ID already owned by another layer in {}; skipping", dimension);
            }
        }
        if (active.equals(next)) return false;
        active.forEach((dimension, layer) -> {
            if (next.get(dimension) != layer) layer.publish(Map.of());
        });
        active = next;
        return true;
    }

    private boolean publishClaims() {
        FTBChunksAPI.API api = FTBChunksAPI.api();
        if (!api.isManagerLoaded()) {
            clear();
            return false;
        }
        Map<ResourceLocation, Map<UUID, TeamClaims>> byWorld = new HashMap<>();
        Map<UUID, String> names = new HashMap<>();
        for (var claim : api.getManager().getAllClaimedChunks()) {
            var position = claim.getPos();
            var dimension = position.dimension().location();
            if (!active.containsKey(dimension)) continue;

            var team = claim.getTeamData().getTeam();
            // FTB Chunks uses Team.getId() for the holder, not Team.getOwner() or PlayerTeam.getTeamId().
            UUID id = team.getId();
            byWorld.computeIfAbsent(dimension, ignored -> new HashMap<>())
                .computeIfAbsent(id, key -> new TeamClaims(names.computeIfAbsent(key,
                    ignored -> team.getName().getString()), new HashSet<>()))
                .cells().add(new Cell(position.x(), position.z()));
        }
        active.forEach((dimension, layer) -> layer.publish(byWorld.getOrDefault(dimension, Map.of())));
        return true;
    }

    void clear() {
        active.values().forEach(layer -> layer.publish(Map.of()));
    }
}
