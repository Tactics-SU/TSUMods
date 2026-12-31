package dk.trains.wagon.infrastructure;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.content.contraptions.actors.seat.SeatBlock;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.decoration.slidingDoor.DoorControl;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import com.simibubi.create.content.trains.bogey.AbstractBogeyBlockEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.station.StationBlock;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackBlockEntity;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.track.TrackShape;

import net.createmod.catnip.data.Couple;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class Loop06 {
    static final boolean wideTank = Boolean.getBoolean("qa.wideTank");
    static final boolean big = Boolean.getBoolean("qa.big");
    static final boolean dock = Boolean.getBoolean("qa.dock");
    static final boolean fluid = dock && Boolean.getBoolean("qa.fluid");
    static final boolean tram = Boolean.getBoolean("qa.tram");

    private static Stock vehicle(int sign, boolean tanker) {
        if (tanker) {
            return Stock.TWIN;
        }
        if (sign == -2) {
            return leadType();
        }
        if (platform) {
            return Stock.COACH;
        }
        if (sign < 0) {
            return Stock.DIESEL;
        }
        if (!dock) {
            return fleet ? Stock.TANKER : Stock.COACH;
        }
        if (Boolean.getBoolean("qa.goods")) {
            return Stock.GOODS_QUAD;
        }
        if (Boolean.getBoolean("qa.battery")) {
            return Stock.BATTERY_QUAD;
        }
        if (fluid) {
            return Stock.TWIN;
        }
        return Boolean.getBoolean("qa.bulk") ? Stock.BOX_QUAD : Stock.BOXCAR;
    }

    static Stock leadType() {
        return tram
                ? Stock.TRAM
                : Boolean.getBoolean("qa.frontCab") ? Stock.FRONT_DIESEL : Stock.DIESEL;
    }

    static final boolean express = Boolean.getBoolean("qa.express");
    static final boolean hills = Boolean.getBoolean("qa.hills");
    static final boolean trip = Boolean.getBoolean("qa.trip");
    static final int extraGap = trip && !tram && Boolean.getBoolean("qa.gap2") ? 1 : 0;
    static final boolean platform = Boolean.getBoolean("qa.platform");
    static final boolean fleet = Boolean.getBoolean("qa.fleet");
    static final boolean engine = Boolean.getBoolean("qa.engine");
    public static BlockPos base;
    static StationBlockEntity stop;
    static Train train;
    static double dist;
    static Vec3 start, prev;
    static int quadrants;
    static Set<Integer> sampled = new HashSet<>();

    static void line(ServerLevel l, TrackBlock t, int x, int z, boolean along, boolean end) {
        var p = base.offset(x, 0, z);
        l.setBlockAndUpdate(
                p,
                t.defaultBlockState()
                        .setValue(TrackBlock.SHAPE, along ? TrackShape.ZO : TrackShape.XO)
                        .setValue(TrackBlock.HAS_BE, end));
    }

    public static void layout(ServerLevel l, BlockPos o) throws Exception {
        base = o;
        for (int x = -50; x <= 16; x += 12) {
            for (int z = trip ? -72 : -48; z <= 52; z += 12) {
                l.setChunkForced((o.getX() + x) >> 4, (o.getZ() + z) >> 4, true);
            }
        }
        TrackBlock t =
                (TrackBlock) BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:track"));
        int north = trip ? -46 : -25;
        if (hills) {
            Class.forName("dk.trains.wagon.infrastructure.Hills")
                    .getDeclaredMethod("build", ServerLevel.class, BlockPos.class, TrackBlock.class)
                    .invoke(null, l, o, t);
        } else {
            for (int x : new int[] {0, -42}) {
                for (int z = north; z <= 25; z++) {
                    line(l, t, x, z, true, z == north || z == 25);
                }
            }
            for (int s : new int[] {-1, 1}) {
                int end = s < 0 ? north : 25, outer = end + 16 * s;
                for (int x = -26; x <= -16; x++) {
                    line(l, t, x, outer, false, x == -26 || x == -16);
                }
                bend(
                        l,
                        t,
                        o.offset(0, 0, end),
                        o.offset(-16, 0, outer),
                        new Vec3(0, 0, s),
                        new Vec3(1, 0, 0));
                bend(
                        l,
                        t,
                        o.offset(-42, 0, end),
                        o.offset(-26, 0, outer),
                        new Vec3(0, 0, s),
                        new Vec3(-1, 0, 0));
            }
        }
        var reg = l.registryAccess().lookupOrThrow(Registries.BLOCK);
        if (platform && !Boolean.getBoolean("qa.night") && !Boolean.getBoolean("qa.baseOnly")) {
            PlatformTest.place(l, o);
        }
        if (trip) {
            // Create ends its assembly scan when the track material changes.
            var rail = l.getBlockState(o);
            for (int z = north + 1; z < (hills ? 35 : 25); z++) {
                if (Math.abs(z) > 20) {
                    l.setBlockAndUpdate(o.south(z), rail);
                }
            }
        }
        for (int z :
                (tram
                        ? new int[] {-17, -4}
                        : trip
                                ? new int[] {
                                    -38 - extraGap,
                                    -25 - extraGap,
                                    -17,
                                    -4,
                                    4 + extraGap,
                                    17 + extraGap
                                }
                                : new int[] {-17, -4, 4, 17})) {
            l.setBlock(
                    o.offset(0, 1, z),
                    BlockStateParser.parseForBlock(
                                    reg,
                                    big
                                            ? "railways:large_create_styled_0_4_0[axis=z]"
                                            : "create:small_bogey[axis=z]",
                                    false)
                            .blockState(),
                    2);
        }

        var player = l.players().getFirst();
        player.setGameMode(GameType.CREATIVE);
        for (int sign : tram ? new int[] {-2} : trip ? new int[] {-2, -1, 1} : new int[] {-1, 1}) {
            boolean tanker = wideTank && sign > 0;
            if (tanker) {
                System.out.println("STOCK TWIN");
            }
            var first =
                    o.offset(
                            0,
                            1,
                            sign == -2
                                    ? (tram ? -17 : -38 - extraGap)
                                    : 17 * sign + (sign > 0 ? extraGap : 0));
            player.setShiftKeyDown(sign == -2 ? Boolean.getBoolean("qa.burner") : sign < 0);
            var stack = vehicle(sign, tanker).item.get().getDefaultInstance();
            if (express && Boolean.getBoolean("qa.paint")) {
                var type = sign == -2 ? leadType() : tanker ? Stock.TWIN : Stock.COACH;
                int paint =
                        Layout.SPEC
                                .paintOrder()
                                .indexOf(sign == -2 ? "red" : sign < 0 ? "blue" : "lime");
                stack =
                        Livery.FACTORY
                                .with(0, DyeColor.byName(Layout.SPEC.paintOrder().get(paint), null))
                                .with(1, DyeColor.YELLOW)
                                .with(2, DyeColor.LIGHT_BLUE)
                                .apply(type.item.get().getDefaultInstance());
            }
            if (tanker && Boolean.getBoolean("qa.modular")) {
                stack = new Sections(Sections.initial()).item();
            }
            if (sign == -1
                    && trip
                    && (extraGap > 0 || Boolean.getBoolean("qa.straight"))
                    && Boolean.getBoolean("qa.works")) {
                stack = Stock.BOX_QUAD.item.get().getDefaultInstance();
            }
            if (Boolean.getBoolean("qa.works")) {
                if (extraGap > 0 && sign == 1 && Boolean.getBoolean("qa.modular")) {
                    CargoEngine.shape(stack, true);
                }
                new Livery(
                                sign == -2 ? DyeColor.BLUE : DyeColor.RED,
                                DyeColor.YELLOW,
                                DyeColor.LIGHT_BLUE,
                                DyeColor.BLACK,
                                DyeColor.GREEN)
                        .apply(stack);
            }
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            var hit = new BlockHitResult(Vec3.atCenterOf(first), Direction.UP, first, false);
            if (!stack.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit))
                    .consumesAction()) {
                throw new IllegalStateException("placement");
            }
            if (big) {
                for (var pos :
                        List.of(
                                first,
                                first.relative(sign > 0 ? Direction.NORTH : Direction.SOUTH, 13))) {
                    if (!Engine.largeDouble(l.getBlockState(pos))
                            || !(l.getBlockEntity(pos) instanceof AbstractBogeyBlockEntity axle)
                            || !axle.getStyle().id.equals(Engine.LARGE_DOUBLE)) {
                        throw new IllegalStateException("Lost 0-4-0 at " + pos);
                    }
                    System.out.println("LARGE " + pos + " " + axle.getStyle().id);
                }
            }
            player.setShiftKeyDown(false);
            if (sign == -2 && Boolean.getBoolean("qa.burner")) {
                var type = leadType();
                var slot = first.above(2).south(type.profile.driver() - 3);
                if (!l.isEmptyBlock(slot)) {
                    throw new IllegalStateException("Driver slot occupied");
                }
                l.setBlockAndUpdate(
                        slot,
                        AllBlocks.BLAZE_BURNER
                                .getDefaultState()
                                .setValue(
                                        BlazeBurnerBlock.HEAT_LEVEL,
                                        BlazeBurnerBlock.HeatLevel.SMOULDERING));
            }
            if (sign == -2) {
                Engine.style(l, first);
                Engine.style(l, first.south(13));
            }
            if (platform || fleet && sign > 0) {
                continue;
            }
            if (sign > 0) {
                for (int side : new int[] {-2, 2}) {
                    for (int z : new int[] {15, 5}) {
                        player.setYRot(side > 0 ? 90 : -90);
                        for (int k = 0; k < 2; k++) {
                            var floor = o.offset(side, 2, z - k);
                            var item = AllBlocks.TRAIN_DOOR.asStack();
                            player.setItemInHand(InteractionHand.MAIN_HAND, item);
                            var click =
                                    new BlockHitResult(
                                            Vec3.atCenterOf(floor).add(0, .5, k == 0 ? .3 : -.3),
                                            Direction.UP,
                                            floor,
                                            false);
                            if (!item.useOn(
                                            new UseOnContext(
                                                    player, InteractionHand.MAIN_HAND, click))
                                    .consumesAction()) {
                                throw new IllegalStateException("slot");
                            }
                        }
                    }
                }
            }

            var driver = first.above(3);
            if (sign < 0 && engine) {
                System.out.println(
                        "BOGEY "
                                + ((AbstractBogeyBlockEntity) l.getBlockEntity(first))
                                        .getStyle()
                                        .id);
                continue;
            }
            if (sign < 0) {
                if (!l.isEmptyBlock(driver)) {
                    throw new IllegalStateException("driver slot blocked");
                }
                l.setBlockAndUpdate(
                        driver,
                        AllBlocks.BLAZE_BURNER
                                .getDefaultState()
                                .setValue(
                                        BlazeBurnerBlock.HEAT_LEVEL,
                                        BlazeBurnerBlock.HeatLevel.SMOULDERING));
            } else {
                l.setBlockAndUpdate(
                        driver.south(),
                        AllBlocks.TRAIN_CONTROLS
                                .getDefaultState()
                                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
                for (int side : new int[] {-1, 1}) {
                    for (int row : new int[] {8, 9, 10, 11, 12, 13, 17}) {
                        l.setBlockAndUpdate(
                                o.offset(side, row == 17 ? 4 : 3, 20 - row),
                                AllBlocks.SEATS.get(DyeColor.CYAN).getDefaultState());
                    }
                }
                l.setBlockAndUpdate(driver, AllBlocks.SEATS.get(DyeColor.BLACK).getDefaultState());
                var sheep = EntityType.SHEEP.create(l);
                sheep.setPersistenceRequired();
                sheep.moveTo(driver.getX() + .5, driver.getY() + .5, driver.getZ() + .5, 0, 0);
                l.addFreshEntity(sheep);
                SeatBlock.sitDown(l, driver, sheep);
            }
        }
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.setGameMode(GameType.SPECTATOR);
        if (platform && !trip) {
            // Temporary controls for Create assembly of an unpowered two-coach test train.
            l.setBlockAndUpdate(
                    o.offset(1, 2, -16),
                    AllBlocks.TRAIN_CONTROLS
                            .getDefaultState()
                            .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));
            SuperGlueEntity glue =
                    new SuperGlueEntity(l, new AABB(o.offset(1, 1, -16)).expandTowards(0, 1, 0));
            l.addFreshEntity(glue);
        }
        var p = o.offset(4, 1, trip && !tram ? -39 - extraGap : -18);
        l.setBlockAndUpdate(p, createStation().defaultBlockState());
        stop = (StationBlockEntity) l.getBlockEntity(p);
        CompoundTag tag = new CompoundTag();
        tag.put(
                "TargetTrack",
                NbtUtils.writeBlockPos(o.north(trip && !tram ? 39 + extraGap : 18).subtract(p)));
        tag.putBoolean("TargetDirection", true);
        tag.putBoolean("Ortho", true);
        stop.edgePoint.read(tag, l.registryAccess(), false);
        if (platform) {
            stop.doorControls.set(DoorControl.WEST);
        }
        stop.notifyUpdate();
        if (Boolean.getBoolean("qa.burner")) {
            Burner.destination(l, o);
        }
    }

    static Block createStation() {
        return AllBlocks.TRACK_STATION.get();
    }

    static void bend(ServerLevel l, TrackBlock t, BlockPos a, BlockPos b, Vec3 from, Vec3 to) {
        var up = new Vec3(0, 1, 0);
        var c =
                new BezierConnection(
                        Couple.create(a, b),
                        Couple.create(
                                t.getCurveStart(l, a, l.getBlockState(a), from),
                                t.getCurveStart(l, b, l.getBlockState(b), to)),
                        Couple.create(from, to),
                        Couple.create(up, up),
                        true,
                        false,
                        TrackMaterial.ANDESITE);
        ((TrackBlockEntity) l.getBlockEntity(a)).addConnection(c);
        ((TrackBlockEntity) l.getBlockEntity(b)).addConnection(c.secondary());
    }

    static void assemble(ServerLevel l, UUID owner) {
        System.out.println(
                "LOOP station "
                        + stop.getStation()
                        + " dir "
                        + stop.getAssemblyDirection()
                        + " target "
                        + stop.edgePoint.getGlobalPosition()
                        + " mode "
                        + stop.tryEnterAssemblyMode());
        l.setBlockAndUpdate(
                stop.getBlockPos(), stop.getBlockState().setValue(StationBlock.ASSEMBLING, true));
        var existing = new HashSet<>(Create.RAILWAYS.trains.keySet());
        stop.assemble(owner);
        if (Create.RAILWAYS.trains.isEmpty()) {
            throw new IllegalStateException(
                    "LOOP assembly failed " + stop.saveWithoutMetadata(l.registryAccess()));
        }
        train =
                Create.RAILWAYS.trains.entrySet().stream()
                        .filter(e -> !existing.contains(e.getKey()))
                        .findFirst()
                        .orElseThrow()
                        .getValue();
        System.out.println(
                "LOOP assembled cars="
                        + train.carriages.size()
                        + " spacing="
                        + train.carriageSpacing);
        if (train.carriages.size()
                        != (Boolean.getBoolean("qa.longTrain") ? 20 : tram ? 1 : trip ? 3 : 2)
                || train.carriages.stream().anyMatch(c -> !c.isOnTwoBogeys())) {
            throw new IllegalStateException("bad consist");
        }
        stop.exitAssemblyMode();
        train.arriveAt(stop.getStation());
        start = prev = train.carriages.getFirst().getLeadingPoint().getPosition(train.graph);
    }

    static void report(String label) {
        for (int i = 0; i < train.carriages.size(); i++) {
            var e = train.carriages.get(i).anyAvailableEntity();
            var flags = e.checkConductors();
            boolean sheep = e.getPassengers().stream().anyMatch(p -> p instanceof Sheep);
            boolean burner =
                    e.getContraption().getBlocks().values().stream()
                            .anyMatch(b -> AllBlocks.BLAZE_BURNER.has(b.state()));
            System.out.println(
                    "CREW "
                            + label
                            + " car="
                            + i
                            + " seats="
                            + e.getContraption().getSeats().size()
                            + " sheep="
                            + sheep
                            + " burner="
                            + burner
                            + " forward="
                            + flags.getFirst()
                            + " backward="
                            + flags.getSecond());
            int total = 0, open = 0;
            for (var info : e.getContraption().getBlocks().values()) {
                var state = info.state();
                if (state.is(platform || i == 0 ? Trains.DOOR.get() : AllBlocks.TRAIN_DOOR.get())) {
                    total++;
                    if (state.getValue(DoorBlock.OPEN)) {
                        open++;
                    }
                }
            }
            System.out.println("DOORS " + label + " car=" + i + " open=" + open + "/" + total);
        }
    }

    static double min = 99, minAt = 0, minBox = 99;
    static int samples = 0;

    static class Body {
        Vec3[] corners, full;

        Body(int idx) {
            var e = train.carriages.get(idx).anyAvailableEntity();
            var pts = new HashSet<Vec3>();
            var all = new HashSet<Vec3>();
            for (var entry : e.getContraption().getBlocks().entrySet()) {
                var b = entry.getKey();
                var state = entry.getValue().state();
                if (state.isAir()) {
                    continue;
                }
                if (state.toString().contains("framedblocks:framed_")) {
                    for (var bb : state.getShape(e.level(), b).toAabbs()) {
                        for (double x : new double[] {bb.minX, bb.maxX}) {
                            for (double z : new double[] {bb.minZ, bb.maxZ}) {
                                pts.add(new Vec3(b.getX() + x, 0, b.getZ() + z));
                            }
                        }
                    }
                }
                for (int x = 0; x <= 1; x++) {
                    for (int z = 0; z <= 1; z++) {
                        var v = new Vec3(b.getX() + x, 0, b.getZ() + z);
                        all.add(v);
                        if (state.toString().contains("framedblocks:framed_")) {
                            continue;
                        }
                        pts.add(v);
                    }
                }
            }
            corners = pts.toArray(Vec3[]::new);
            full = all.toArray(Vec3[]::new);
            System.out.println(
                    "BODY "
                            + idx
                            + " count="
                            + e.getContraption().getBlocks().size()
                            + " corners="
                            + corners.length
                            + " full="
                            + full.length);
            if (corners.length < 90) {
                throw new IllegalStateException("incomplete body");
            }
        }
    }

    static Body[] bodies;
    static Vec3[][] last;
    static Vec3[][] initial = new Vec3[3][];
    static Vec3[] anchor = new Vec3[2], axis = new Vec3[3];

    static Vec3[] pose(int i) {
        var c = train.carriages.get(i);
        var d = c.getDimensional(Level.OVERWORLD);
        var z = d.rotationAnchors.getSecond().subtract(d.rotationAnchors.getFirst()).normalize();
        if (initial[i] == null) {
            var e = c.anyAvailableEntity();
            var p = e.toGlobalVector(Vec3.ZERO, 1);
            initial[i] =
                    new Vec3[] {
                        p.subtract(d.positionAnchor),
                        e.toGlobalVector(new Vec3(1, 0, 0), 1).subtract(p),
                        e.toGlobalVector(new Vec3(0, 0, 1), 1).subtract(p)
                    };
            axis[i] = z;
            System.out.println("POSE " + i + " " + Arrays.toString(initial[i]) + " dir " + z);
        }
        double ca = axis[i].dot(z), sa = axis[i].z * z.x - axis[i].x * z.z;
        Vec3[] a = new Vec3[3];
        for (int j = 0; j < 3; j++) {
            var v = initial[i][j];
            a[j] = new Vec3(ca * v.x + sa * v.z, v.y, ca * v.z - sa * v.x);
        }
        a[0] = a[0].add(d.positionAnchor);
        return a;
    }

    static double gap(Vec3[][] pose, boolean box) {
        double max = -999;
        for (int j = 0; j < 2; j++) {
            for (int k = 0; k < 4; k++) {
                Vec3 axis =
                        switch (k) {
                            case 0 -> pose[j][1];
                            case 1 -> pose[j][2];
                            case 2 -> pose[j][1].add(pose[j][2]).normalize();
                            default -> pose[j][1].subtract(pose[j][2]).normalize();
                        };
                double[] lo = {999, 999}, hi = {-999, -999};
                for (int i = 0; i < 2; i++) {
                    double d = pose[i][0].subtract(pose[0][0]).dot(axis),
                            dx = pose[i][1].dot(axis),
                            dz = pose[i][2].dot(axis);
                    for (Vec3 v : box ? bodies[i].full : bodies[i].corners) {
                        double a = d + v.x * dx + v.z * dz;
                        lo[i] = Math.min(lo[i], a);
                        hi[i] = Math.max(hi[i], a);
                    }
                }
                max = Math.max(max, Math.max(lo[0] - hi[1], lo[1] - hi[0]));
            }
        }
        return max;
    }

    static void measure() {
        if (bodies == null) {
            bodies = new Body[] {new Body(0), new Body(1)};
        }
        var poses = new Vec3[][] {pose(0), pose(1)};
        double g = gap(poses, false), q = gap(poses, true);
        if (last != null) {
            for (int n = 1; n < 8; n++) {
                Vec3[][] mid = new Vec3[2][3];
                for (int i = 0; i < 2; i++) {
                    for (int j = 0; j < 3; j++) {
                        var v = last[i][j].lerp(poses[i][j], n / 8.);
                        mid[i][j] = j == 0 ? v : v.normalize();
                    }
                }
                g = Math.min(g, gap(mid, false));
                q = Math.min(q, gap(mid, true));
            }
        }
        last = poses;
        if (g < min) {
            min = g;
            minAt = dist;
        }
        if (q < minBox) {
            minBox = q;
        }
        if (samples++ == 0 || ticks % 50 == 0) {
            System.out.println("CLEAR now=" + g + " full=" + q + " min=" + min + " at=" + minAt);
        }
        if (g <= 0) {
            System.out.println("contact " + g + " at " + dist);
        }
    }

    static int ticks;

    static boolean step() {
        if (++ticks % 100 == 0) {
            System.out.println("LOOP tick " + ticks + " speed=" + train.speed + " dist=" + dist);
        }
        if (train.derailed || train.graph == null) {
            throw new IllegalStateException("derailed");
        }
        Vec3 p = train.carriages.getFirst().getLeadingPoint().getPosition(train.graph);
        dist += p.distanceTo(prev);
        prev = p;
        measure();
        var r = p.subtract(Vec3.atCenterOf(base));
        if (r.z < -30) {
            quadrants |= 1;
        }
        if (r.x < -38) {
            quadrants |= 2;
        }
        if (r.z > 30) {
            quadrants |= 4;
        }
        if (sampled.add((int) (dist / 15))) {
            System.out.println("LOOP distance=" + dist + " pos=" + r + " gates=" + quadrants);
        }
        if (dist > 180 && quadrants == 7 && p.distanceTo(start) < .33) {
            train.speed = train.targetSpeed = 0;
            System.out.println(
                    "CLEAR FINAL samples="
                            + samples
                            + " min="
                            + min
                            + " full="
                            + minBox
                            + " at="
                            + minAt);
            System.out.println(
                    "LOOP COMPLETE "
                            + dist
                            + " return="
                            + p.distanceTo(start)
                            + " cars="
                            + train.carriages.size());
            return true;
        }
        train.manualTick = true;
        train.targetSpeed = train.speed = .46;
        return false;
    }
}
