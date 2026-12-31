package dk.tracks;

import dk.tracks.application.GradeFormat;
import dk.tracks.application.GradePlanner;
import dk.tracks.domain.ChunkCoverage;
import dk.tracks.domain.GradeSettings;
import java.util.HashSet;
import java.util.Set;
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
        System.out.println("Domain tests passed: limits, saved profiles, reverse travel, chunk coverage");
    }

    private static void limits() {
        var defaults = GradeSettings.DEFAULT;
        var personal = new GradeSettings(64, 4, 128);
        check(personal.cappedAt(0).equals(personal), "disabled server limit");
        check(personal.cappedAt(256).equals(personal), "personal limit must win");
        check(personal.cappedAt(64).maxDistance() == 64, "server limit must win");
        var capped = defaults.cappedAt(32);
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
        check(GradeFormat.unpack(0x04320230).equals(saved), "V3 loading");
        var axis = new Vec3(1, 0, 0);
        var end = new Vec3(47, -5, 0);
        var down = GradePlanner.plan(Vec3.ZERO, end, axis, axis.scale(-1));
        var up = GradePlanner.plan(end, Vec3.ZERO, axis.scale(-1), axis, 4, GradeSettings.DEFAULT.cappedAt(1));
        check(down != null && down.ratio().equals("5:32"), "preferred grade");
        check(up != null, "placement limits must not change an existing track");
        for (int i = 0; i <= 100; i++) {
            double t = i / 100.0;
            check(down.sample(Vec3.ZERO, end, t, false).closerThan(up.sample(end, Vec3.ZERO, 1 - t, false), 1e-7),
                    "reverse sample " + i);
        }
        check(GradePlanner.plan(Vec3.ZERO, end, axis, axis.scale(-1), 5, saved) == null, "unknown version");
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
