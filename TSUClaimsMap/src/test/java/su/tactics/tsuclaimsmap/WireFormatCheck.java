package su.tactics.tsuclaimsmap;

import com.google.gson.Gson;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import su.tactics.tsuclaimsmap.ClaimGeometry.Cell;
import su.tactics.tsuclaimsmap.ClaimLayer.TeamClaims;
import xyz.jpenilla.squaremap.api.Key;
import xyz.jpenilla.squaremap.api.LayerProvider;

import static su.tactics.tsuclaimsmap.DeveloperCheck.FIRST;
import static su.tactics.tsuclaimsmap.DeveloperCheck.SECOND;
import static su.tactics.tsuclaimsmap.DeveloperCheck.expect;

/** Exercises exactly the pinned squaremap serializer, offline (no Minecraft/squaremap server or FTB fixture). */
final class WireFormatCheck {
    private static final String BEFORE = "QA Before < > & \" ' &lt;";
    private static final String AFTER = "QA After < > & \" ' &lt;";
    private static final Set<String> LAYER_FIELDS = Set.of("id", "name", "control", "hide", "order", "z_index", "markers");
    private static final Set<String> MARKER_FIELDS = Set.of("type", "points", "color", "weight", "fillColor", "fillOpacity", "popup");

    static void run(Path fixtures) throws Exception {
        Class<?> writerType = Class.forName("xyz.jpenilla.squaremap.common.task.UpdateMarkers");
        var writer = writerType.getConstructors()[0].newInstance(new Object[]{null});
        var method = writerType.getDeclaredMethod("serializeLayer", Key.class, LayerProvider.class, List.class);
        method.setAccessible(true);
        var layer = new ClaimLayer();
        Set<Cell> ring = new HashSet<>();
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            if (x != 0 || z != 0) ring.add(new Cell(x, z));
        }
        for (var test : Map.of("&lt;", "&amp;lt;", "<>", "&lt;&gt;", "&", "&amp;", "\"'", "&quot;&#39;").entrySet()) {
            layer.publish(Map.of(FIRST, new TeamClaims(test.getKey(), ring)));
            expect(markers(serialize(method, writer, layer)).getFirst().get("popup").equals(test.getValue()),
                "independent escaped text case: " + test.getKey());
        }
        layer.publish(Map.of(FIRST, new TeamClaims(BEFORE, ring)));
        var before = serialize(method, writer, layer);
        expect(markers(before).getFirst().get("popup").equals("QA Before &lt; &gt; &amp; &quot; &#39; &amp;lt;"), "serialized escaped name");
        layer.publish(Map.of(FIRST, new TeamClaims(AFTER, ring)));
        var after = serialize(method, writer, layer);
        expect(markers(after).getFirst().get("popup").equals("QA After &lt; &gt; &amp; &quot; &#39; &amp;lt;"), "serialized escaped rename");
        var renamed = new HashMap<>(markers(after).getFirst());
        renamed.put("popup", markers(before).getFirst().get("popup"));
        expect(renamed.equals(markers(before).getFirst()), "rename changes only popup content, not shape or style");
        layer.publish(Map.of(SECOND, new TeamClaims(AFTER, ring)));
        expect(serialize(method, writer, layer).equals(after), "changing internal ID alone cannot be observed in JSON");

        layer.publish(Map.of(FIRST, new TeamClaims("Aa", ring)));
        var equalHashBefore = List.copyOf(layer.getMarkers()); // Exactly the writer's List.copyOf input to hashing.
        layer.publish(Map.of(FIRST, new TeamClaims("BB", ring)));
        var publishedAfter = layer.getMarkers();
        var equalHashAfter = List.copyOf(publishedAfter);
        expect(!equalHashBefore.equals(equalHashAfter) && equalHashBefore.hashCode() == equalHashAfter.hashCode(),
            "Aa and BB collide after squaremap's copy but compare unequal as marker lists");
        expect(markers(serialize(method, writer, layer)).getFirst().get("popup").equals("BB"), "Aa→BB wire text is unchanged by the fix");
        layer.publish(Map.of(FIRST, new TeamClaims("BB", ring)));
        expect(publishedAfter == layer.getMarkers(), "no new snapshot on a rescan of BB");

        var pinched = new HashSet<>(ring);
        pinched.remove(new Cell(-1, -1)); // Centre hole now touches the outside only at (0,0).
        layer.publish(Map.of(FIRST, new TeamClaims(AFTER, pinched)));
        var pinch = serialize(method, writer, layer);
        layer.publish(Map.of());
        var empty = serialize(method, writer, layer);
        expect(markers(empty).isEmpty(), "same keyed layer still serializes with zero claims");
        if (fixtures != null) {
            Files.createDirectories(fixtures);
            fixtures(fixtures.resolve("before.json"), before, 1);
            fixtures(fixtures.resolve("after.json"), after, 2);
            fixtures(fixtures.resolve("pinch.json"), pinch, 3);
            fixtures(fixtures.resolve("empty.json"), empty, 4);
        }
        System.out.println("PASS: squaremap 1.3.2 serializer whitelist; separate entity/symbol/quote cases; rename-only popup and same-ID empty output");
        System.out.println("PASS: Aa→BB collides in squaremap's copy/hash path but differs under exact list comparison; idle rescan retains the snapshot");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> serialize(Method method, Object writer, ClaimLayer layer) throws Exception {
        var result = (Map<String, Object>) method.invoke(writer, Key.of(TSUClaimsMap.MOD_ID), layer, new ArrayList<>(layer.getMarkers()));
        expect(result.keySet().equals(LAYER_FIELDS) && result.get("id").equals("tsuclaimsmap"), "layer metadata whitelist: " + result.keySet());
        for (var marker : markers(result)) {
            expect(marker.keySet().equals(MARKER_FIELDS), "marker fields: " + marker.keySet());
            expect(marker.get("type").equals("polygon"), "only native polygon markers");
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> markers(Map<String, Object> layer) {
        return (List<Map<String, Object>>) layer.get("markers");
    }

    private static void fixtures(Path file, Map<String, Object> layer, long timestamp) throws Exception {
        var timed = new HashMap<>(layer);
        timed.put("timestamp", timestamp);
        Files.writeString(file, new Gson().toJson(List.of(timed)));
    }
}
