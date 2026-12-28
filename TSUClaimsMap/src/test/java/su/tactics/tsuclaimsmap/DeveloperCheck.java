package su.tactics.tsuclaimsmap;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import su.tactics.tsuclaimsmap.ClaimGeometry.Cell;
import su.tactics.tsuclaimsmap.ClaimLayer.TeamClaims;
import xyz.jpenilla.squaremap.api.Point;
import xyz.jpenilla.squaremap.api.marker.Marker;
import xyz.jpenilla.squaremap.api.marker.Polygon;

public final class DeveloperCheck {
    static final UUID FIRST = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    static final UUID SECOND = UUID.fromString("00000000-0000-0000-0000-0000000000b2");

    public static void main(String[] args) throws Exception {
        scheduleAndFallbackRename();
        geometryAndNames();
        snapshotPublication();
        GeometryOracleCheck.run();
        scalingSanity();
        WireFormatCheck.run(args.length == 0 ? null : Path.of(args[0]));
    }

    private static void scheduleAndFallbackRename() throws InterruptedException {
        RefreshSchedule clock = new RefreshSchedule();
        ClaimLayer layer = new ClaimLayer();
        Set<Cell> one = Set.of(new Cell(0, 0));
        clock.advance();
        expect(clock.inspectWorlds() && clock.snapshotDue(), "initial scan on tick 1");
        layer.publish(Map.of(FIRST, new TeamClaims("Before", one)));
        var before = layer.getMarkers();
        clock.reconciled();
        for (int tick = 2; tick <= 20; tick++) {
            clock.advance();
            expect(!clock.inspectWorlds() && !clock.snapshotDue(), "no idle scan before world poll");
        }
        clock.advance();
        expect(clock.inspectWorlds() && !clock.snapshotDue(), "idle world poll without FTB scan");

        Thread signaler = Thread.startVirtualThread(clock::signal);
        signaler.join();
        // Signal first seen at tick 22, then a burst on every tick through tick 26.
        for (int tick = 22; tick <= 26; tick++) {
            clock.signal();
            clock.advance();
            expect(clock.snapshotDue() == (tick == 26), "bounded coalescing, tick " + tick);
        }
        clock.reconciled();
        for (int tick = 27; tick < 226; tick++) {
            clock.advance();
            expect(!clock.snapshotDue(), "burst must not trigger a second scan, tick " + tick);
        }
        clock.advance();
        expect(clock.snapshotDue(), "fallback with no event");
        layer.publish(Map.of(FIRST, new TeamClaims("After", one)));
        expect(before.iterator().next().markerOptions().clickTooltip().equals("Before")
            && layer.getMarkers().iterator().next().markerOptions().clickTooltip().equals("After"), "fallback sample catches silent rename");
        clock.signal(); // A signal after advance(), even before publish, survives reconciliation.
        clock.reconciled();
        for (int tick = 227; tick <= 231; tick++) {
            clock.advance();
            expect(clock.snapshotDue() == (tick == 231), "preserve concurrent signal around publication, tick " + tick);
        }
        System.out.println("PASS: initial + bounded coalescing + no-event fallback rename + concurrent signal");
    }

    private static void geometryAndNames() {
        ClaimLayer layer = new ClaimLayer();
        expect(layer.getLabel().equals("Приваты FTB Chunks") && layer.showControls() && layer.getMarkers().isEmpty(), "initial empty, visible control");
        var extreme = new ClaimLayer();
        extreme.publish(Map.of(FIRST, new TeamClaims("Signed", Set.of(new Cell(Integer.MIN_VALUE, Integer.MAX_VALUE),
            new Cell(Integer.MAX_VALUE, Integer.MAX_VALUE)))));
        var signed = polygons(extreme);
        expect(signed.size() == 2, "integer neighbors must not wrap");
        expect(signed.getFirst().mainPolygon().equals(List.of(Point.of(-34_359_738_368L, 34_359_738_352L),
            Point.of(-34_359_738_352L, 34_359_738_352L), Point.of(-34_359_738_352L, 34_359_738_368L),
            Point.of(-34_359_738_368L, 34_359_738_368L))), "long signed chunk corners");

        Set<Cell> ring = new HashSet<>();
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            if (x != 0 || z != 0) ring.add(new Cell(x, z));
        }
        Set<Cell> center = Set.of(new Cell(0, 0));
        String label = "QA < > & \" ' &lt;";
        String html = "QA &lt; &gt; &amp; &quot; &#39; &amp;lt;";
        layer.publish(Map.of(FIRST, new TeamClaims(label, ring), SECOND, new TeamClaims(label, center)));
        var original = polygons(layer);
        expect(original.size() == 2 && original.getFirst().negativeSpace().size() == 1, "same name: separate owners, true hole for foreign claim");
        expect(original.getLast().negativeSpace().isEmpty(), "foreign claim fills only its own cell");
        expect(original.stream().allMatch(p -> p.markerOptions().clickTooltip().equals(html)
            && p.markerOptions().hoverTooltip() == null), "popup is escaped once (including pre-escaped entity); no hover duplicate");
        ClaimLayer otherWorld = new ClaimLayer();
        otherWorld.publish(Map.of(FIRST, new TeamClaims(label, center)));
        expect(polygons(otherWorld).size() == 1 && polygons(otherWorld).getFirst().negativeSpace().isEmpty(), "other world has separate snapshot");

        layer.publish(Map.of(FIRST, new TeamClaims("Renamed", ring), SECOND, new TeamClaims(label, center)));
        var renamed = polygons(layer);
        expect(renamed.getFirst().mainPolygon().equals(original.getFirst().mainPolygon())
            && renamed.getFirst().negativeSpace().getFirst() == original.getFirst().negativeSpace().getFirst(), "reuse the outline on rename");
        expect(renamed.getFirst().markerOptions().clickTooltip().equals("Renamed") && renamed.getLast() == original.getLast(),
            "rename only the affected owner's marker");

        // The FTB input projection contains only these values; changing force state produces identical inputs.
        var snapshot = layer.getMarkers();
        var rescan = new LinkedHashMap<UUID, TeamClaims>();
        rescan.put(SECOND, new TeamClaims(label, center));
        rescan.put(FIRST, new TeamClaims("Renamed", new HashSet<>(ring)));
        layer.publish(rescan);
        expect(layer.getMarkers() == snapshot, "no delta on same public projection, including a force-only change");
        var reversed = new ArrayList<>(ring);
        Collections.reverse(reversed);
        ClaimLayer recreated = new ClaimLayer();
        recreated.publish(Map.of(SECOND, new TeamClaims("Renamed", new HashSet<>(reversed)), FIRST, new TeamClaims(label, center)));
        expect(new ArrayList<>(recreated.getMarkers()).equals(new ArrayList<>(snapshot)), "public order/rings do not depend on private IDs");

        Set<Cell> joined = new HashSet<>(Set.of(new Cell(-2, 0), new Cell(-1, 0), new Cell(0, 0)));
        layer.publish(Map.of(FIRST, new TeamClaims(label, joined), SECOND, new TeamClaims(label, Set.of(new Cell(1, 0)))));
        expect(polygons(layer).size() == 2, "adjacent equal names stay separate");
        joined.remove(new Cell(-1, 0));
        expect(polygons(layer).size() == 2 && polygons(layer).getFirst().mainPolygon().contains(Point.of(16, 0)), "input set was copied");
        layer.publish(Map.of(FIRST, new TeamClaims(label, joined)));
        expect(polygons(layer).size() == 2, "split at removed bridge");
        joined.add(new Cell(-1, 0));
        layer.publish(Map.of(FIRST, new TeamClaims(label, joined)));
        expect(polygons(layer).size() == 1, "merge over restored bridge");
        layer.publish(Map.of());
        expect(layer.getMarkers().isEmpty() && snapshot.size() == 2, "last removal and stable old view");
        try {
            snapshot.clear();
            throw new AssertionError("snapshot is mutable");
        } catch (UnsupportedOperationException expected) {
            // Correct: an async iterator may continue walking the prior list.
        }
        System.out.println("PASS: signed bounds, foreign hole, equal names, per-world layers, split/merge, rename-only geometry reuse, unchanged force projection, empty tombstone");
    }

    private static void snapshotPublication() throws InterruptedException {
        ClaimLayer layer = new ClaimLayer();
        Set<Cell> left = Set.of(new Cell(-3, 0), new Cell(-1, 0));
        Set<Cell> right = Set.of(new Cell(1, 0), new Cell(3, 0));
        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread reader = Thread.ofPlatform().uncaughtExceptionHandler((thread, error) -> failure.set(error)).start(() -> {
            start.countDown();
            for (int i = 0; i < 10_000; i++) {
                Collection<Marker> snapshot = layer.getMarkers();
                if (snapshot.isEmpty()) continue;
                List<Double> xs = snapshot.stream().map(m -> ((Polygon) m).mainPolygon().getFirst().x()).toList();
                String label = snapshot.iterator().next().markerOptions().clickTooltip();
                expect((xs.equals(List.of(-48d, -16d)) && label.equals("L")) || (xs.equals(List.of(16d, 48d)) && label.equals("R")),
                    "async reader got a partial snapshot: " + xs);
                expect(snapshot.stream().allMatch(m -> m.markerOptions().clickTooltip().equals(label)), "mixed labels in one snapshot");
            }
        });
        start.await();
        for (int i = 0; i < 10_000; i++) {
            layer.publish(switch (i % 3) { case 0 -> Map.of(); case 1 -> Map.of(FIRST, new TeamClaims("L", left)); default -> Map.of(FIRST, new TeamClaims("R", right)); });
        }
        reader.join();
        if (failure.get() != null) throw new AssertionError(failure.get());
        System.out.println("PASS: whole concurrent snapshots (10,000 reads and writes)");
    }

    private static void scalingSanity() {
        Set<Cell> dense = new HashSet<>();
        for (int x = -200; x < 200; x++) for (int z = -125; z < 125; z++) dense.add(new Cell(x, z));
        long start = System.nanoTime();
        var layer = new ClaimLayer();
        layer.publish(Map.of(FIRST, new TeamClaims("Dense", dense)));
        var compact = polygons(layer);
        expect(compact.size() == 1 && compact.getFirst().mainPolygon().size() == 4 && compact.getFirst().negativeSpace().isEmpty(), "dense contour compacted");
        long changed = System.nanoTime();
        var published = layer.getMarkers();
        layer.publish(Map.of(FIRST, new TeamClaims("Dense", new HashSet<>(dense))));
        expect(layer.getMarkers() == published, "unchanged large sample is not republished");
        long unchanged = System.nanoTime();
        Set<Cell> sparse = new HashSet<>();
        for (int i = 0; i < 4_096; i++) sparse.add(new Cell(-200_000 * i, 450_000 * i));
        layer.publish(Map.of(FIRST, new TeamClaims("Sparse", sparse)));
        expect(layer.getMarkers().size() == 4_096, "does not scan a huge sparse bounding box");
        System.out.printf("PASS: load sanity dense %,d→1 (%d ms), unchanged (%d ms), sparse %,d→%,d (%d ms); not an SLO%n",
            dense.size(), (changed - start) / 1_000_000, (unchanged - changed) / 1_000_000,
            sparse.size(), layer.getMarkers().size(), (System.nanoTime() - unchanged) / 1_000_000);
    }

    static List<Polygon> polygons(ClaimLayer layer) {
        return layer.getMarkers().stream().map(Polygon.class::cast).toList();
    }

    static void expect(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
