package dk.tracks;

import dk.tracks.application.GradeFormat;
import dk.tracks.application.GradePlanner;
import dk.tracks.application.NetworkScan;
import dk.tracks.domain.ChunkCoverage;
import dk.tracks.domain.GradeSettings;
import dk.tracks.domain.SmartGrade;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

public final class DomainTests {
    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }

    public static void main(String[] args) {
        limits();
        profiles();
        chunks();
        networkScan();
        largeNetwork();
        System.out.println("Domain tests passed: limits, saved profiles, reverse travel, chunks, scan budget");
    }

    private static void limits() {
        GradeSettings defaults = GradeSettings.DEFAULT;
        var personal = new GradeSettings(64, 4, 128);
        check(personal.cappedAt(0).equals(personal), "disabled server limit");
        check(personal.cappedAt(256).equals(personal), "personal limit must win");
        check(personal.cappedAt(64).maxDistance() == 64, "server limit must win");
        GradeSettings capped = defaults.cappedAt(32);
        check(capped.permits(BlockPos.ZERO, new BlockPos(32, 1, 0)), "XZ ignores height");
        check(!capped.permits(BlockPos.ZERO, new BlockPos(32, 0, 1)), "server diagonal limit");
        check(defaults.permits(BlockPos.ZERO, new BlockPos(256, 256, 0)), "global boundary");
        check(!defaults.permits(BlockPos.ZERO, new BlockPos(256, 257, 0)), "global overflow");
        check(!GradeSettings.validPreference(2) && !GradeSettings.validPreference(66), "invalid preference");
        check(GradeSettings.validPreference(0) && GradeSettings.validPreference(65), "presets");
    }

    private static void profiles() {
        var saved = new GradeSettings(48, 2, 200, 4);
        check(GradeFormat.pack(saved) == 0x04320230, "V3 bit layout");
        check(GradeFormat.unpack(0x04320230).orElseThrow().equals(saved), "V3 loading");
        check(GradeFormat.unpack(0).isEmpty(), "empty NBT");
        check(GradeFormat.unpack(0x04320230, 363).isEmpty(), "oversized distance");
        check(GradeSettings.parse(7, 0, 0).isEmpty(), "invalid radius");
        check(GradeSettings.parse(8, 0, 362).isPresent(), "valid boundary");
        var axis = new Vec3(1, 0, 0);
        var end = new Vec3(47, -5, 0);
        SmartGrade down = GradePlanner.plan(Vec3.ZERO, end, axis, axis.scale(-1))
                .orElseThrow();
        SmartGrade up = GradePlanner.plan(end, Vec3.ZERO, axis.scale(-1), axis, 4, GradeSettings.DEFAULT.cappedAt(1))
                .orElseThrow();
        check(down.ratio().equals("5:32"), "preferred grade");
        check(up.ratio().equals(down.ratio()), "placement limits must not change an existing track");
        for (int i = 0; i <= 100; i++) {
            double t = i / 100.0;
            check(down.sample(Vec3.ZERO, end, t, false).closerThan(up.sample(end, Vec3.ZERO, 1 - t, false), 1e-7),
                    "reverse sample " + i);
        }
        check(GradePlanner.plan(Vec3.ZERO, end, axis, axis.scale(-1), 5, saved).isEmpty(), "unknown version");
    }

    private static void networkScan() {
        List<Integer> nodes = new ArrayList<>(List.of(1, 2));
        List<Integer> seen = new ArrayList<>();
        NetworkScan<Integer, Integer, Integer> scan = new NetworkScan<>(
                List.of(1), graph -> nodes, (graph, node) -> List.of(10 * node, 10 * node + 1));
        BiConsumer<Integer, Integer> collect = (node, edge) -> seen.add(edge);
        check(scan.advance(2, collect) == NetworkScan.Status.BUSY && seen.isEmpty(), "graph and node cost");
        check(scan.advance(1, collect) == NetworkScan.Status.BUSY && seen.equals(List.of(10)), "one edge");
        check(scan.advance(5, collect) == NetworkScan.Status.COMPLETE, "finish scan");
        check(seen.equals(List.of(10, 11, 20, 21)), "no lost or repeated edges");

        scan = new NetworkScan<>(List.of(1), graph -> nodes, (graph, node) -> List.of());
        check(scan.advance(2, collect) == NetworkScan.Status.BUSY, "pause before edit");
        nodes.add(3);
        check(scan.advance(1, collect) == NetworkScan.Status.INVALIDATED, "discard stale scan");
        check(seen.size() == 4, "no edge after invalidation");
    }

    private static void largeNetwork() {
        List<Integer> nodes = IntStream.range(0, 10000).boxed().toList();
        NetworkScan<Integer, Integer, Integer> scan = new NetworkScan<>(
                List.of(1), graph -> nodes, (graph, node) -> List.of(node, node + 1));
        List<Integer> seen = new ArrayList<>();
        int budget = 64;
        // One graph, 10,000 nodes, two directed edges per node.
        int ticks = Math.ceilDiv(1 + 3 * nodes.size(), budget);
        for (int tick = 1; tick <= ticks; tick++) {
            int before = seen.size();
            NetworkScan.Status status = scan.advance(budget, (node, edge) -> seen.add(edge));
            check(seen.size() - before <= budget, "per-tick edge limit");
            check(status == (tick == ticks ? NetworkScan.Status.COMPLETE : NetworkScan.Status.BUSY), "scan length");
        }
        check(seen.size() == 2 * nodes.size(), "complete large network");
    }

    private static void chunks() {
        var requested = new HashSet<Long>();
        ChunkCoverage.needed(new long[] {1, 2, 3}, key -> key == 2, requested::add);
        ChunkCoverage.needed(new long[] {3, 4}, key -> key == 2, requested::add);
        check(requested.equals(Set.of(1L, 3L)), "no ticket propagation into adjacent arcs");
        var path = new HashSet<Long>();
        ChunkCoverage.trace(path::add, new Vec3(-17, 0, -1), new Vec3(-4, 1, -1),
                new Vec3(8, 2, -1), new Vec3(16, 3, -1));
        check(path.equals(Set.of(-2L, -1L, -4294967296L, -4294967295L)), "negative chunk coordinates");
    }
}
