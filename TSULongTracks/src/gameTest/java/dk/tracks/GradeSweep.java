package dk.tracks;

import com.simibubi.create.AllDataComponents;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackPlacement;
import com.simibubi.create.content.trains.track.TrackShape;
import dk.tracks.application.GradePlanner;
import dk.tracks.domain.GradeSettings;
import dk.tracks.domain.SmartGrade;
import dk.tracks.infrastructure.minecraft.PlayerGrades;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Optional;
import java.util.Random;
import java.util.TreeMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("tsulongtracks")
@PrefixGameTestTemplate(false)
public class GradeSweep {
    private static final long SEED = 2601211L;
    private static final Vec3 EAST = new Vec3(1, 0, 0);

    private static void check(boolean ok, String id, String reason) {
        if (!ok) {
            throw new IllegalStateException(id + " " + reason);
        }
    }

    private static String inspect(int distance, int drop, Vec3 origin, Vec3 axis, String id, int samples) {
        int d = distance - 1;
        Vec3 b = origin.add(axis.scale(d)).add(0, -drop, 0);
        Vec3 opposite = axis.scale(-1);
        Optional<SmartGrade> forward = GradePlanner.plan(origin, b, axis, opposite);
        Optional<SmartGrade> backward = GradePlanner.plan(b, origin, opposite, axis);
        check(forward.isPresent() == backward.isPresent(), id, "asymmetric plan");
        boolean far = distance * distance + drop * drop > 131072;
        boolean steep = Math.round(Math.hypot(distance, drop) + 1) < Math.max(6, drop * (drop < 4 ? 4 : 3));
        if (far || steep || d < 9 || drop < 3 || 3 * drop > d) {
            check(forward.isEmpty(), id, "ineligible slope");
        }
        if (forward.isEmpty()) {
            return (far ? "distance" : steep ? "too_steep" : "standard") + ",,,,,,,,,,,";
        }
        SmartGrade g = forward.orElseThrow();
        SmartGrade reverse = backward.orElseThrow();
        check(g.entrance + g.middleRun() + g.exit == d && g.middleRun() > 0, id, "bad span");
        check(g.firstDrop() + g.middleDrop() + g.lastDrop() == drop && g.grade <= 1, id, "bad rise");
        double minimum = SmartGrade.minimumBend(g.grade) - 1e-8;
        check(g.version == 4 && g.entryBend() >= minimum && g.exitBend() >= minimum, id, "short bend");
        check(g.before >= 0 && g.after >= g.before && g.after - g.before <= 1
                        && g.entryBend() + g.exitBend() + g.before + g.after <= d + 1e-8,
                id, "bend past join");
        double last = 0;
        var prev = origin;
        for (int i = 0; i <= samples; i++) {
            double t = (double) i / samples;
            var p = g.sample(origin, b, t, false);
            var tangent = g.sample(origin, b, t, true);
            var oppositePoint = reverse.sample(b, origin, 1 - t, false);
            check(p.distanceTo(oppositePoint) < 1e-6, id, "reverse position");
            check(Math.abs(tangent.length() - g.length) < 1e-6, id, "derivative");
            double x = p.subtract(origin).dot(axis);
            double slope = -tangent.y / tangent.horizontalDistance();
            check(slope >= -1e-9 && slope <= g.grade + 1e-9, id, "slope overshoot");
            if (i == 0 || i == samples) {
                check(Math.abs(slope) < 1e-8 && p.distanceTo(i == 0 ? origin : b) < 1e-7, id, "end");
            }
            if (i > 0) {
                check(p.y <= prev.y + 1e-8 && p.subtract(prev).dot(axis) > 0, id, "backtracking");
            }
            check(Math.abs(Math.atan(slope) - Math.atan(last)) <= (1.0001 / 48) * g.length / samples + 1e-8, id,
                    "curvature");
            if (x < g.before || x > d - g.after) {
                check(Math.abs(slope) < 1e-9, id, "flat");
            }
            if (x >= g.before + g.entryBend() && x <= d - g.after - g.exitBend()) {
                check(Math.abs(origin.y - p.y - g.firstDrop() - (x - g.entrance) * g.grade) < 1e-7, id, "middle");
                check(Math.abs(slope - g.grade) < 1e-8, id, "tangent");
            } else if (x < g.before + g.entryBend()) {
                check(slope >= last - 1e-8, id, "entry");
            } else {
                check(slope <= last + 1e-8, id, "exit");
            }
            last = slope;
            prev = p;
        }
        // Invert arc length independently at the two joins.
        for (double x : new double[] {g.before + g.entryBend(), d - g.after - g.exitBend()}) {
            double lo = 0, hi = 1;
            for (int i = 0; i < 48; i++) {
                double t = (lo + hi) / 2;
                if (g.sample(origin, b, t, false).subtract(origin).dot(axis) < x) {
                    lo = t;
                } else {
                    hi = t;
                }
            }
            double y = origin.y - g.sample(origin, b, hi, false).y;
            check(Math.abs(y - (g.firstDrop() + (x - g.entrance) * g.grade)) < 1e-7, id, "join height");
            check(Math.abs(g.sample(origin, b, lo, true).subtract(g.sample(origin, b, hi, true)).length()) < 1e-6, id,
                    "kink");
        }
        int a = g.middleDrop(), r = g.middleRun();
        int gcd = java.math.BigInteger.valueOf(a).gcd(java.math.BigInteger.valueOf(r)).intValue();
        return "smart," + g.entrance + "," + g.firstDrop() + "," + r + "," + a + "," + g.exit + "," + g.lastDrop() + ","
                + (a / gcd) + ":" + (r / gcd) + "," + g.entryBend() + "," + g.exitBend() + "," + g.before + ","
                + g.after;
    }

    @GameTest(template = "empty", timeoutTicks = 300)
    public static void sweep(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var track = (TrackBlock) BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:track"));
        var state = track.defaultBlockState().setValue(TrackBlock.SHAPE, TrackShape.XO);
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        new PlayerGrades(player).setEnabled(true);
        player.setYRot(-90);
        var a = new BlockPos(-4000, 260, 3000);
        level.setBlockAndUpdate(a, state);
        var item = new ItemStack(track);
        player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, new ItemStack(track));
        new PlayerGrades(player).request(new GradeSettings(48, GradeSettings.FIVE_IN_32, 256));
        check(new PlayerGrades(player).settings().maxDistance() == 256, "limit", "missing player setting");
        item.set(AllDataComponents.TRACK_CONNECTING_FROM,
                new TrackPlacement.ConnectingFrom(
                        a, EAST, new Vec3(0, 1, 0), track.getCurveStart(level, a, state, EAST)));
        var message = TrackPlacement.PlacementInfo.class.getDeclaredField("message");
        message.setAccessible(true);
        for (int i = 1; i <= 4; i++) {
            int d = 15 + 32 * i;
            SmartGrade g = GradePlanner.plan(Vec3.ZERO, new Vec3(d, -5 * i, 0), EAST, EAST.scale(-1))
                    .orElseThrow();
            check(g.ratio().equals("5:32") && g.before == 1 && g.after == 2 && g.entryBend() == 12
                            && g.exitBend() == 12,
                    "5:32", "standard " + i);
            SmartGrade classic = GradePlanner.plan(
                    Vec3.ZERO, new Vec3(24 + 25 * i, -5 * i, 0), EAST, EAST.scale(-1), 4, new GradeSettings(48, 5, 0))
                    .orElseThrow();
            check(classic.before == 4 && classic.after == 4 && classic.entryBend() == 16
                            && classic.exitBend() == 16 && classic.ratio().equals("1:5"),
                    "1:5", "standard " + i);
        }
        var rows = new ArrayList<String>();
        rows.add("drop,status,entry_run,entry_drop,middle_run,middle_drop,exit_run,exit_drop,ratio,entry_bend,"
                 + "exit_bend,before,after,create");
        for (int dy = 1; dy <= 256; dy++) {
            String row = inspect(256, dy, Vec3.ZERO, EAST, "drop=" + dy, 4096);
            // Empty inventory stops after Create's actual geometry and price checks.
            var result = TrackPlacement.tryConnect(level, player, a.offset(256, -dy, 0), state, item, false, true);
            String reason = String.valueOf(message.get(result));
            check(reason.contains(dy <= 91 ? "not_enough_tracks" : "too_steep"), "drop=" + dy, "Create: " + reason);
            rows.add(dy + "," + row + "," + reason);
        }
        Files.write(Path.of("grades.csv"), rows);
        rows.clear();
        rows.add("distance,drop,status,entry_run,entry_drop,middle_run,middle_drop,exit_run,exit_drop,ratio,entry_bend,"
                 + "exit_bend,before,after");
        int smart = 0;
        for (int dx = 1; dx <= 362; dx++) {
            for (int dy = 1; dx * dx + dy * dy <= 131072; dy++) {
                String row = inspect(dx, dy, Vec3.ZERO, EAST, dx + "/" + dy, 128);
                if (row.startsWith("smart")) {
                    smart++;
                }
                rows.add(dx + "," + dy + "," + row);
            }
        }
        Files.write(Path.of("profiles.csv"), rows);
        System.out.println("GRADE ALL total=" + (rows.size() - 1) + " smart=" + smart);
        Random rng = new Random(SEED);
        var counts = new TreeMap<String, Integer>();
        for (int i = 0; i < 10000; i++) {
            int dx = rng.nextInt(2, 401);
            int dy = switch (i % 5) {
                case 0 -> Math.max(1, dx / 3 + rng.nextInt(-2, 3));
                case 1 -> Math.max(1, (int) Math.sqrt(Math.max(0, 131072 - dx * dx)) + rng.nextInt(-1, 2));
                case 2 -> rng.nextInt(1, 257);
                default -> rng.nextInt(1, Math.max(2, dx / 3 + 1));
            };
            Vec3 axis = switch (rng.nextInt(4)) {
                case 0 -> EAST;
                case 1 -> EAST.scale(-1);
                case 2 -> new Vec3(0, 0, -1);
                default -> new Vec3(0, 0, 1);
            };
            var start = new Vec3(rng.nextInt(-300000, 300000), rng.nextInt(-64, 320), rng.nextInt(-300000, 300000));
            String row = inspect(dx, dy, start, axis, "seed=" + SEED + " i=" + i + " run=" + dx + " drop=" + dy, 256);
            counts.merge(row.split(",")[0], 1, Integer::sum);
        }
        System.out.println("GRADE SWEEP PASSED seed=" + SEED + " random=" + counts);
        h.succeed();
    }
}
