package su.tactics.tsuclaimsmap;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import su.tactics.tsuclaimsmap.ClaimGeometry.Cell;
import su.tactics.tsuclaimsmap.ClaimGeometry.Outline;
import xyz.jpenilla.squaremap.api.LayerProvider;
import xyz.jpenilla.squaremap.api.Point;
import xyz.jpenilla.squaremap.api.marker.Marker;
import xyz.jpenilla.squaremap.api.marker.MarkerOptions;

/** Single writer (server tick), multiple readers (squaremap marker writer). Public for the cache mixin's type check. */
public final class ClaimLayer implements LayerProvider {
    static final String LABEL = "Приваты FTB Chunks";
    private static final Color COLOR = new Color(0xE08A28);
    // The top-left vertex of an outer ring is also the origin of one of its cells.
    // Sort by that unique position, not by private team IDs or by labels.
    private static final Comparator<PlacedMarker> ORDER = Comparator
        .comparingDouble((PlacedMarker entry) -> entry.anchor().x()).thenComparingDouble(entry -> entry.anchor().z());

    private Map<UUID, TeamSnapshot> teams = Map.of(); // Private to the server thread.
    private volatile List<Marker> markers = List.of();

    ClaimLayer() {}

    void publish(Map<UUID, TeamClaims> next) {
        Map<UUID, TeamSnapshot> replacement = new HashMap<>();
        boolean changed = false;
        for (var entry : next.entrySet()) {
            TeamClaims claims = entry.getValue();
            if (claims.cells().isEmpty()) continue;
            TeamSnapshot old = teams.get(entry.getKey());
            TeamSnapshot updated = TeamSnapshot.refresh(old, claims);
            replacement.put(entry.getKey(), updated);
            changed |= updated != old;
        }
        if (!changed && replacement.size() == teams.size()) return;

        List<PlacedMarker> placed = new ArrayList<>();
        replacement.values().forEach(team -> placed.addAll(team.markers()));
        placed.sort(ORDER);
        List<Marker> published = List.copyOf(placed.stream().map(PlacedMarker::marker).toList());
        teams = replacement;
        if (!markers.equals(published)) {
            markers = published; // Whole snapshot; neither the list nor its markers are mutated after publication.
        }
    }

    @Override public String getLabel() { return LABEL; }
    @Override public int layerPriority() { return 88; }
    @Override public Collection<Marker> getMarkers() { return markers; }

    record TeamClaims(String name, Set<Cell> cells) {}

    private record PlacedMarker(Point anchor, Marker marker) {}

    private record TeamSnapshot(String name, Set<Cell> cells, List<Outline> outlines, List<PlacedMarker> markers) {
        static TeamSnapshot refresh(TeamSnapshot old, TeamClaims claims) {
            boolean sameCells = old != null && old.cells.equals(claims.cells());
            if (sameCells && old.name.equals(claims.name())) return old;

            Set<Cell> cells = sameCells ? old.cells : Set.copyOf(claims.cells());
            List<Outline> outlines = sameCells ? old.outlines : ClaimGeometry.outlines(cells);
            MarkerOptions style = MarkerOptions.builder()
                .stroke(true).strokeColor(COLOR).strokeWeight(1)
                .fill(true).fillColor(COLOR).fillOpacity(0.35).fillRule(MarkerOptions.FillRule.EVENODD)
                .clickTooltip(escapePopupText(claims.name())).build();
            List<PlacedMarker> markers = outlines.stream().map(outline -> new PlacedMarker(outline.outer().getFirst(),
                Marker.polygon(outline.outer(), outline.holes()).markerOptions(style))).toList();
            return new TeamSnapshot(claims.name(), cells, outlines, markers);
        }
    }

    private static String escapePopupText(String name) {
        // squaremap passes popup strings to Leaflet's innerHTML. Escape plain text exactly once here.
        return name.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
