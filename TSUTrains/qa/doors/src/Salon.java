package dk.trains.wagon.infrastructure;

import com.simibubi.create.content.contraptions.actors.seat.SeatEntity;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;

import java.util.HashSet;
import java.util.Set;

final class Salon extends Loop06 {
    static final Set<String> shots = new HashSet<>();
    static double startZ;

    static void client(Minecraft mc, int n) {
        mc.options.fov().set(n >= 103 && n < 132 ? 61 : 76);
        mc.options.keyUse.setDown(n >= 43 && n < 46 || n >= 151 && n < 154);
        mc.options.keyShift.setDown(n >= 58 && n < 62 || n >= 229 && n < 234);
        String view =
                n >= 90 && n < 98
                        ? "aisle"
                        : n >= 118 && n < 128
                                ? "pair"
                                : n >= 164 && n < 171
                                        ? "rider"
                                        : n >= 202 && n < 211
                                                ? "travel"
                                                : n >= 293 && n < 301 ? "evening" : null;
        if (view != null && shots.add(view)) {
            Screenshot.grab(
                    mc.gameDirectory,
                    (tram ? "tram-" : "coach-") + "salon-" + view + ".png",
                    mc.getMainRenderTarget(),
                    System.out::println);
        }
    }

    static void tick(ServerLevel l, ServerPlayer pl, int n) {
        double z = tram ? -10.5 : 10.5;
        if (n == 31 || n == 135) {
            pl.setGameMode(GameType.SURVIVAL);
            pl.teleportTo(l, .5, -57, z, 90, 49);
        }
        if (n == 54 || n == 66 || n == 162 || n == 220 || n == 241) {
            System.out.println(
                    "SALON " + n + " vehicle=" + pl.getVehicle() + " pos=" + pl.position());
        }
        if (n == 54 && !(pl.getVehicle() instanceof SeatEntity)
                || (n == 66 || n == 241) && pl.isPassenger()
                || (n == 162 || n == 220)
                        && pl.getVehicle() != train.carriages.getLast().anyAvailableEntity()
                || n == 220 && Math.abs(pl.getZ() - startZ) < 5) {
            throw new IllegalStateException("Passenger interaction at tick " + n);
        }
        if (n == 68) {
            pl.stopRiding();
            pl.setGameMode(GameType.SPECTATOR);
        }
        if (n == 80 || n == 245) {
            if (n == 245) {
                pl.setGameMode(GameType.SPECTATOR);
                l.setDayTime(18000);
            }
            double dz = n == 245 ? pl.getZ() - startZ : 0;
            Trip.camera(l, pl, .5, -55.47, z - (tram ? 3.7 : 5.8) + dz, .5, -56.14, z + 2 + dz);
        }
        if (n == 106) {
            double table = z + (tram ? 1.5 : -1.5);
            Trip.camera(l, pl, 1.96, -55.37, table + .44, -.64, -56.16, table);
        }
        if (n == 129) {
            var car = train.carriages.getLast().anyAvailableEntity();
            var places =
                    car.getContraption().getBlocks().values().stream()
                            .filter(b -> b.state().is(Trains.PASSENGER_SEAT.get()))
                            .toList();
            if (places.size() != (tram ? 8 : 12)
                    || places.stream()
                            .anyMatch(b -> !car.getContraption().getSeats().contains(b.pos()))) {
                throw new IllegalStateException("Passenger seat map");
            }
            System.out.println("SALON mapped " + places.size());
        }
        if (n == 160) {
            startZ = pl.getZ();
            pl.connection.teleport(pl.getX(), pl.getY(), pl.getZ(), tram ? -24 : -156, 12);
        }
        if (n == 173) {
            train.leaveStation();
        }
        if (n >= 173) {
            train.manualTick = true;
            train.targetSpeed = train.speed = n < 224 ? .22 : 0;
        }
        if (n == 308) {
            BerPhoto.finished = true;
        }
    }
}
