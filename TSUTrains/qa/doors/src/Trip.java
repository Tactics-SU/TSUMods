package dk.trains.wagon.infrastructure;

import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.lighting.LayerLightEventListener;
import net.minecraft.world.phys.Vec3;

final class Trip extends Loop06 {
    static final boolean instruments = Boolean.getBoolean("qa.instruments");
    static volatile int arrival;
    static int shot, shotGroup;
    static boolean entered, exited;

    static void movingLight(Minecraft mc, int n, LayerLightEventListener light) {
        for (var entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof CarriageContraptionEntity car)
                    || car.getContraption() == null) {
                continue;
            }
            for (var part : car.getContraption().getBlocks().values()) {
                if (!(part.state().getBlock() instanceof LitEngine body)
                        || TrainLights.power(body.stock, Engine.cell(part.state())) != 15) {
                    continue;
                }
                var pos = BlockPos.containing(car.toGlobalVector(Vec3.atCenterOf(part.pos()), 1));
                if (pos.getX() > -38 || pos.getX() < -46) {
                    continue;
                }
                int amount = light.getLightValue(pos);
                if (!entered && pos.getZ() >= -19 && pos.getZ() <= -12 && amount >= 13) {
                    entered = true;
                    System.out.println("TUNNEL ENTER " + n + " " + pos + " light=" + amount);
                }
                if (entered && !exited && pos.getZ() >= 11 && amount <= 1) {
                    exited = true;
                    System.out.println("TUNNEL EXIT " + n + " " + pos + " light=" + amount);
                }
            }
        }
    }

    static void client(Minecraft mc, int n) {
        if (Boolean.getBoolean("qa.works")) {
            WorksPhoto.client(mc, n);
            return;
        }
        if (Boolean.getBoolean("qa.salon")) {
            Salon.client(mc, n);
            return;
        }
        if (Boolean.getBoolean("qa.night")) {
            if (shot == n) {
                return;
            }
            shot = n;
            mc.options.fov().set(56);
            if (n % 10 == 0 && n >= 50) {
                var light = mc.level.getLightEngine().getLayerListener(LightLayer.BLOCK);
                // The rear-cab diesel mounts its headlamps one block below the front-cab model.
                int lampY = leadType() == Stock.DIESEL ? -58 : -57;
                int nose = light.getLightValue(new BlockPos(1, lampY, -41));
                int aisle = light.getLightValue(new BlockPos(0, -56, 10));
                int tail = light.getLightValue(new BlockPos(2, -57, 20));
                if (Boolean.getBoolean("qa.autoLights")) {
                    if (n >= 360) {
                        movingLight(mc, n, light);
                    }
                    if (n >= 500 && !exited) {
                        throw new IllegalStateException("Tunnel did not switch in motion");
                    }
                    boolean on = n == 50 || n == 100 || n == 160;
                    if (on || n == 70 || n == 130 || n == 200) {
                        if (on ? nose != 15 || aisle < 11 : nose > 0 || aisle > 0) {
                            throw new IllegalStateException(
                                    "Automatic lights " + n + " nose=" + nose + " aisle=" + aisle);
                        }
                        if (tail < 8) {
                            throw new IllegalStateException("Tail off " + n);
                        }
                        System.out.println("AUTO OK " + n + " lit=" + on);
                    }
                } else if (express && !tram && Boolean.getBoolean("qa.frontCab")) {
                    if ((n == 60 || n == 130) && (nose < 14 || aisle < 11 || tail < 7)) {
                        throw new IllegalStateException("dark train " + n);
                    }
                    if (n >= 400 && nose + aisle + tail != 0) {
                        throw new IllegalStateException("stale train light " + n);
                    }
                }
                System.out.println(
                        "NIGHT "
                                + n
                                + " nose="
                                + nose
                                + " aisle="
                                + aisle
                                + " tail="
                                + tail
                                + " time="
                                + mc.level.getDayTime());
            }
            for (int t : new int[] {65, 101, 132, 165, 201, 245, 285, 337, 380, 412, 425, 482}) {
                if (n >= t && n < t + 4 && shotGroup != t) {
                    shotGroup = t;
                    Screenshot.grab(
                            mc.gameDirectory,
                            (Boolean.getBoolean("qa.autoLights") ? "auto-light-" : "night-")
                                    + t
                                    + ".png",
                            mc.getMainRenderTarget(),
                            System.out::println);
                }
            }
            return;
        }
        if (Boolean.getBoolean("qa.exitCheck")) {
            ExitCheck.client(mc, n);
            return;
        }
        if (shot == n || n < 40) {
            return;
        }
        if (big) {
            mc.options.fov().set(53);
            if (n == 85
                    || n == 86
                    || (n >= 199 && n <= 227 && n % 2 == 0)
                    || (n >= 372 && n <= 387 && n % 2 == 0)
                    || (n >= 428 && n <= 444 && n % 2 == 0)
                    || (n >= 581 && n <= 605 && n % 2 == 0)
                    || (wideTank && n >= 461 && n <= 541 && n % 2 == 0)) {
                shot = n;
                Screenshot.grab(
                        mc.gameDirectory,
                        (wideTank ? "wide-" : "axle-") + n + ".png",
                        mc.getMainRenderTarget(),
                        System.out::println);
            }
            return;
        }
        if (instruments && n < 75 && n % 5 == 0) {
            mc.options.fov().set(73);
            shot = n;
            Screenshot.grab(
                    mc.gameDirectory,
                    "chair-" + n + ".png",
                    mc.getMainRenderTarget(),
                    System.out::println);
            return;
        }
        if (instruments) {
            mc.options.fov().set(68);
            if (n >= 110 && n <= 248 && n % 2 == 0) {
                shot = n;
                Screenshot.grab(
                        mc.gameDirectory,
                        "console-" + n + ".png",
                        mc.getMainRenderTarget(),
                        System.out::println);
            }
            return;
        }
        if (Boolean.getBoolean("qa.burner")) {
            if (n >= 100 && n % 10 == 0) {
                shot = n;
                Screenshot.grab(
                        mc.gameDirectory,
                        "auto-" + n + ".png",
                        mc.getMainRenderTarget(),
                        System.out::println);
            }
            return;
        }
        if (express && n == 114) {
            shot = n;
            Screenshot.grab(
                    mc.gameDirectory, "seated.png", mc.getMainRenderTarget(), System.out::println);
        }
        if (hills && n >= 254 && n <= 635 && n % 3 == 0) {
            shot = n;
            Screenshot.grab(
                    mc.gameDirectory,
                    "grade-" + n + ".png",
                    mc.getMainRenderTarget(),
                    System.out::println);
            return;
        }
        if ((n >= 125 && n <= 134)
                || (n >= 185 && n <= 310)
                || (n >= 474 && n <= 590)
                || (arrival > 0 && n - arrival >= 35 && n - arrival <= 85)) {
            shot = n;
            Screenshot.grab(
                    mc.gameDirectory,
                    "trip-" + n + ".png",
                    mc.getMainRenderTarget(),
                    System.out::println);
        }
    }

    static void camera(
            ServerLevel l,
            ServerPlayer pl,
            double x,
            double y,
            double z,
            double tx,
            double ty,
            double tz) {
        double dx = tx - x, dz = tz - z;
        pl.teleportTo(
                l,
                x,
                y - 1.62,
                z,
                (float) Math.toDegrees(Math.atan2(-dx, dz)),
                (float) Math.toDegrees(Math.atan2(y - ty, Math.hypot(dx, dz))));
    }

    static void doors(String stage) {
        report(stage);
        for (int i = tram ? 0 : 1; i < train.carriages.size(); i++) {
            var e = train.carriages.get(i).anyAvailableEntity();
            for (var b : e.getContraption().getBlocks().values()) {
                if (b.state().is(Trains.DOOR.get())) {
                    var v = e.toGlobalVector(Vec3.atCenterOf(b.pos()), 1);
                    if (v.x < 0 && v.y < -56) {
                        System.out.println(
                                "ENTRY "
                                        + stage
                                        + " "
                                        + i
                                        + " "
                                        + v.x
                                        + " "
                                        + v.y
                                        + " "
                                        + v.z
                                        + " "
                                        + b.state().getValue(DoorBlock.OPEN));
                    }
                }
            }
        }
    }

    static void tick(ServerLevel l, ServerPlayer pl, int n) {
        if (Boolean.getBoolean("qa.works")) {
            WorksPhoto.tick(l, pl, n);
            return;
        }
        if (Boolean.getBoolean("qa.salon")) {
            Salon.tick(l, pl, n);
            return;
        }
        if (Boolean.getBoolean("qa.night")) {
            if (Boolean.getBoolean("qa.autoLights")) {
                if (n == 27) {
                    l.setDayTime(18000);
                }
                if (n == 51 || n == 104) {
                    l.setDayTime(6000);
                }
                if (n == 190) {
                    for (int z = -32; z <= 5; z++) {
                        for (int x = -49; x <= -35; x++) {
                            l.setBlock(
                                    new BlockPos(x, -50, z),
                                    Blocks.DEEPSLATE_TILES.defaultBlockState(),
                                    2);
                            if (x == -49 || x == -35) {
                                for (int y = -59; y < -50; y++) {
                                    l.setBlock(
                                            new BlockPos(x, y, z),
                                            Blocks.STONE_BRICKS.defaultBlockState(),
                                            2);
                                }
                            }
                        }
                    }
                }
                if (n == 72) {
                    l.setDayTime(18000);
                }
                if (n == 137 || n == 174) {
                    var block = n == 137 ? Blocks.DEEPSLATE_TILES : Blocks.AIR;
                    for (int z = -56; z <= 34; z++) {
                        for (int x = -12; x <= 12; x++) {
                            l.setBlock(new BlockPos(x, -50, z), block.defaultBlockState(), 2);
                            if (Math.abs(x) == 12) {
                                for (int y = -59; y < -50; y++) {
                                    l.setBlock(new BlockPos(x, y, z), block.defaultBlockState(), 2);
                                }
                            }
                        }
                    }
                }
            } else if (n == 27) {
                l.setDayTime(18000);
            }
            if (n == 32 || n == 83) {
                camera(l, pl, -8, -53, -52, 0, -56, -39);
            }
            if (n == 110) {
                camera(l, pl, .5, -55.4, 3, .5, -55.5, 17);
            }
            if (n == 143) {
                camera(l, pl, 6, -54, 29, 0, -56, 18);
            }
            if (Boolean.getBoolean("qa.autoLights") && (n == 110 || n == 143)) {
                camera(l, pl, -8, -53, -52, 0, -56, -39);
            }
            if (n == 175) {
                camera(l, pl, -14, -54, -2, 0, -56, -8);
            }
            if (n == 208) {
                train.leaveStation();
            }
            if (n >= 208) {
                train.manualTick = true;
                train.targetSpeed = train.speed = .46;
            }
            if (n == 218) {
                camera(l, pl, -28, -50, -51, -7, -56, -53);
            }
            if (n == 254) {
                camera(l, pl, -45, -52, -39, -31, -56, -59);
            }
            if (n == 302) {
                camera(l, pl, -52, -53, -17, -42, -56, -41);
            }
            if (n == 355) {
                camera(l, pl, -48, -54, -17, -42, -56, -34);
            }
            if (n == 390) {
                camera(l, pl, -51, -53, -3, -42, -56, -20);
            }
            if (Boolean.getBoolean("qa.autoLights")) {
                if (n == 390) {
                    camera(l, pl, -46, -54, -2, -42, -56, -19);
                }
                if (n == 444) {
                    camera(l, pl, -50, -54, 23, -42, -56, 8);
                }
                if (n == 514) {
                    BerPhoto.finished = true;
                }
            } else if (n == 422) {
                BerPhoto.finished = true;
            }
            return;
        }
        if (Boolean.getBoolean("qa.exitCheck")) {
            ExitCheck.tick(l, pl, n);
            return;
        }
        if (Boolean.getBoolean("qa.burner")) {
            Burner.test(l, pl, n);
            return;
        }
        if (instruments && (n == 36 || n == 55)) {
            var type = leadType();
            double z = (tram ? -16.5 : -37.5) + type.profile.driver() - 3;
            if (n == 36) {
                camera(l, pl, -1.23, -54.82, z - .94, .5, -55.47, z - .2);
            } else {
                camera(l, pl, 2.2, -54.68, z + .24, .5, -55.47, z - .45);
            }
        }
        if (express && n >= 95 && n <= 119) {
            var cab = train.carriages.getFirst().anyAvailableEntity();
            var desk =
                    cab.getContraption().getBlocks().values().stream()
                            .filter(b -> b.state().is(Trains.CONSOLE.get()))
                            .findFirst()
                            .orElseThrow()
                            .pos();
            if (n == 95) {
                var seat =
                        cab.toGlobalVector(
                                Vec3.atCenterOf(cab.getContraption().getSeats().getFirst()), 1);
                pl.setGameMode(GameType.CREATIVE);
                pl.teleportTo(l, seat.x, seat.y, seat.z, 180, 25);
                if (!cab.handlePlayerInteraction(
                        pl,
                        cab.getContraption().getSeats().getFirst(),
                        Direction.UP,
                        InteractionHand.MAIN_HAND)) {
                    throw new IllegalStateException("Driver seat interaction failed");
                }
                if (instruments) {
                    pl.connection.teleport(pl.getX(), pl.getY(), pl.getZ(), 180, 32);
                }
            }
            if (tram && (n == 99 || n == 102)) {
                var door =
                        cab.getContraption().getBlocks().values().stream()
                                .filter(
                                        b ->
                                                b.state().is(Trains.SERVICE.get())
                                                        && b.state().getValue(DoorBlock.HALF)
                                                                == DoubleBlockHalf.LOWER)
                                .findFirst()
                                .orElseThrow()
                                .pos();
                if (!cab.canInteractWithBlock(pl, door, 5)
                        || !cab.handlePlayerInteraction(
                                pl, door, Direction.NORTH, InteractionHand.MAIN_HAND)) {
                    throw new IllegalStateException("Cab door out of reach");
                }
                for (var at : new BlockPos[] {door, door.above()}) {
                    if (cab.getContraption().getBlocks().get(at).state().getValue(DoorBlock.OPEN)
                            != (n == 99)) {
                        throw new IllegalStateException("Cab door state");
                    }
                }
                System.out.println("SERVICE door open=" + (n == 99));
            }
            if (n == 103) {
                if (pl.getVehicle() != cab
                        || !cab.canInteractWithBlock(pl, desk, 5)
                        || !cab.handlePlayerInteraction(
                                pl, desk, Direction.UP, InteractionHand.MAIN_HAND)
                        || !cab.getControllingPlayer().filter(pl.getUUID()::equals).isPresent()) {
                    throw new IllegalStateException("Driver could not take control from the seat");
                }
                System.out.println("CONSOLE driver in control " + desk);
            }
            if (n == 119) {
                cab.stopControlling(desk);
                if (instruments) {
                    return;
                }
                pl.stopRiding();
                pl.setGameMode(GameType.SPECTATOR);
                camera(l, pl, 20, -45, -56, 0, -55, -26);
            }
        }
        if (instruments && n >= 120) {
            if (n == 135) {
                train.leaveStation();
            }
            double v = Math.min(.74, Math.max(0, Math.min(n - 135, 227 - n) * .022));
            train.manualTick = true;
            train.targetSpeed = train.speed = v;
            if (n >= 251) {
                BerPhoto.finished = true;
            }
            return;
        }
        if (n == 33) {
            camera(l, pl, -30, -33, 34, 0, -55, -10);
        }
        if (n == 70 && express) {
            camera(l, pl, 20, -45, -56, 0, -55, -26);
        }
        if (n == 135) {
            doors("start");
        }
        if (n == 150) {
            train.leaveStation();
        }
        if (n == 172) {
            camera(l, pl, -17, -44, -46, -4.2, -55, -56);
        }
        if (n == 244) {
            camera(l, pl, -4.1, -34, -56.6, -4.1, -55, -56.59);
        }
        if (n == 450) {
            camera(l, pl, -25, -43, 24, -37, -55, 36);
        }
        if (n == 530) {
            camera(l, pl, -15, -40, 24, -5, -55, 36);
        }
        if (n == 665) {
            camera(l, pl, -28, -33, 33, 0, -55, -10);
        }
        if (hills) {
            if (n == 250) {
                camera(l, pl, -22, -37, -41, -36, -51, -57);
            }
            if (n == 342) {
                camera(l, pl, -65, -46, -26, -42, -51, -21);
            }
            if (n == 435) {
                camera(l, pl, -65, -45, 6, -42, -50, 5);
            }
            if (n == 509) {
                camera(l, pl, -61, -45, 26, -42, -51, 12);
            }
            if (n == 564) {
                camera(l, pl, -22, -43, 32, -37, -54, 46);
            }
        }
        if (big) {
            if (n == 72) {
                camera(l, pl, -14, -56.6, -31, .5, -56.6, -31);
            }
            if (n == 188) {
                camera(l, pl, -14, -55.65, -51, -5, -55.65, -57);
            }
            if (n == 359) {
                camera(l, pl, -56, -54, -18, -41.5, -54, -18);
            }
            if (n == 415) {
                camera(l, pl, -56, -52, 7, -41.5, -52, 7);
            }
            if (wideTank) {
                if (n == 458) {
                    camera(l, pl, -56, -54, -18, -41.5, -54, -18);
                }
                if (n == 503 || n == 510 || n == 531) {
                    camera(l, pl, -56, -52, 7, -41.5, -52, 7);
                }
            }
            if (n == 577) {
                camera(l, pl, 5, -57, 55, -4, -57, 46);
            }
        }
        if (n < 155) {
            return;
        }
        if (n == 190) {
            report("moving");
        }
        if (arrival > 0) {
            if (n == arrival + 52) {
                camera(l, pl, -6.8, -54, -16, -1.5, -56, -17);
            }
            if (n == arrival + 80) {
                doors("return");
            }
            if (n >= arrival + 88) {
                BerPhoto.finished = true;
            }
            return;
        }
        if (train.derailed || train.graph == null || n > 1050) {
            throw new IllegalStateException("trip failed");
        }
        Vec3 point = train.carriages.getFirst().getLeadingPoint().getPosition(train.graph);
        dist += point.distanceTo(prev);
        prev = point;
        StringBuilder line = new StringBuilder("TRACE ").append(n).append(' ').append(dist);
        if (hills) {
            line = new StringBuilder("HILL ").append(n).append(' ').append(dist);
            for (var car : train.carriages) {
                var e = car.anyAvailableEntity();
                var origin = e.toGlobalVector(Vec3.ZERO, 1);
                for (var v :
                        new Vec3[] {
                            origin,
                            e.toGlobalVector(new Vec3(1, 0, 0), 1).subtract(origin),
                            e.toGlobalVector(new Vec3(0, 1, 0), 1).subtract(origin),
                            e.toGlobalVector(new Vec3(0, 0, 1), 1).subtract(origin)
                        }) {
                    line.append(' ').append(v.x).append(' ').append(v.y).append(' ').append(v.z);
                }
            }
        } else {
            for (int i = 0; i < 3; i++) {
                var m = pose(i);
                for (var v : m) {
                    line.append(' ').append(v.x).append(' ').append(v.z);
                }
            }
        }
        System.out.println(line);
        double remaining = point.z - start.z;
        if (dist > 240 && point.x > -.1 && remaining < .01) {
            train.speed = train.targetSpeed = 0;
            train.arriveAt(stop.getStation());
            arrival = n;
            System.out.println(
                    "ARRIVAL "
                            + n
                            + " distance="
                            + dist
                            + " error="
                            + point.distanceTo(start)
                            + " speed="
                            + train.speed);
            return;
        }
        train.manualTick = true;
        double speed =
                dist > 240 ? Math.min(.46, Math.min(remaining, .06 + .045 * remaining)) : .46;
        train.targetSpeed = train.speed = speed;
    }
}
