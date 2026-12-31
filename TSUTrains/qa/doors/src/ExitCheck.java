package dk.trains.wagon.infrastructure;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.Locale;

// Drive actual client inputs from inside a single motor coach. No interaction handler shortcuts.
final class ExitCheck extends Loop06 {
    static int shot;

    static void client(Minecraft mc, int n) {
        if (n < 100) {
            return;
        }
        mc.options.keyUse.setDown(n >= 145 && n < 148 || n >= 218 && n < 221);
        mc.options.keyUp.setDown(n >= 252 && n < 271);
        if (shot != n && n % 5 == 0) {
            shot = n;
            Screenshot.grab(
                    mc.gameDirectory,
                    "exit-" + n + ".png",
                    mc.getMainRenderTarget(),
                    System.out::println);
        }
    }

    static void tick(ServerLevel l, ServerPlayer pl, int n) {
        if (n < 95) {
            return;
        }
        var car = train.carriages.getFirst().anyAvailableEntity();
        if (n == 110) {
            train.leaveStation();
        }
        if (n >= 110) {
            train.manualTick = true;
            train.speed = train.targetSpeed = n < 176 ? .055 : 0;
        }
        var c = car.getContraption();
        var side =
                c.getBlocks().values().stream()
                        .filter(b -> b.state().is(Trains.DOOR.get()))
                        .filter(b -> car.toGlobalVector(Vec3.atCenterOf(b.pos()), 1).x < 0)
                        .min(Comparator.comparingDouble(b -> b.pos().getZ()))
                        .orElseThrow()
                        .pos();
        var door = car.toGlobalVector(Vec3.atCenterOf(side), 1);
        if (n == 100 || n == 133 || n == 201) {
            pl.setGameMode(GameType.SURVIVAL);
            pl.teleportTo(l, .5, -57, door.z, 90, 8);
        }
        if (n == 201) {
            pl.teleportTo(l, .5, -57, door.z, -90, 8);
        }
        if (n == 240) {
            // Return to the side facing the platform, preserving the player's actual position.
            pl.connection.teleport(pl.getX(), pl.getY(), pl.getZ(), 90, 8);
        }
        if (n % 5 == 0) {
            int west = 0, east = 0;
            for (var leaf : c.getBlocks().values()) {
                if (!leaf.state().is(Trains.DOOR.get()) || !leaf.state().getValue(DoorBlock.OPEN)) {
                    continue;
                }
                if (car.toGlobalVector(Vec3.atCenterOf(leaf.pos()), 1).x < 0) {
                    west++;
                } else {
                    east++;
                }
            }
            System.out.printf(
                    Locale.ROOT,
                    "EXIT %d speed=%.3f west=%d east=%d player=%.2f %.2f %.2f doorZ=%.2f%n",
                    n,
                    train.speed,
                    west,
                    east,
                    pl.getX(),
                    pl.getY(),
                    pl.getZ(),
                    door.z);
        }
        if (n >= 287) {
            BerPhoto.finished = true;
        }
    }
}
