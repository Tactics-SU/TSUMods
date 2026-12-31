package dk.trains.wagon.infrastructure;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.zip.InflaterInputStream;

class PlatformTest {
    static final int[] doors = {-18, -17, -4, -3, 3, 4, 17, 18};
    static int lastShot;

    static void place(ServerLevel l, BlockPos o) throws Exception {
        String bp = Files.readString(Path.of(System.getProperty("qa.platformFile"))).strip();
        var reg = l.registryAccess().lookupOrThrow(Registries.BLOCK);
        try (var in =
                new DataInputStream(
                        new InflaterInputStream(
                                new ByteArrayInputStream(
                                        Base64.getUrlDecoder().decode(bp.substring(4)))))) {
            System.out.println("PLATFORM " + in.readUTF());
            for (int v : new int[] {-11, -1, -20, 2, 5, 20}) {
                if (in.readShort() != v) {
                    throw new IOException("bounds");
                }
            }
            var states = new BlockState[in.readUnsignedShort()];
            for (int i = 0; i < states.length; i++) {
                states[i] = BlockStateParser.parseForBlock(reg, in.readUTF(), false).blockState();
            }
            for (int z = -20; z <= 20; z++) {
                for (int y = -1; y <= 5; y++) {
                    for (int x = -11; x <= 2; x++) {
                        var s = states[in.readUnsignedShort()];
                        var p = o.offset(x, y, z);
                        l.setBlock(p, s, 2);
                        if (l.getBlockEntity(p) instanceof SignBlockEntity sign) {
                            sign.updateText(
                                    t ->
                                            t.setMessage(0, Component.literal("ВЫХОД В ГОРОД"))
                                                    .setMessage(1, Component.literal("------>")),
                                    true);
                        }
                    }
                }
            }
        }
        for (int z = -19; z <= 19; z++) {
            var edge = o.offset(-3, 1, z);
            if (!l.getBlockState(edge).isCollisionShapeFullBlock(l, edge)
                    || !l.isEmptyBlock(edge.above())
                    || !l.isEmptyBlock(edge.above(2))) {
                throw new IOException("edge " + z);
            }
        }
        System.out.println("PLATFORM clear 39");
    }

    static void client(Minecraft mc, int n) {
        int t = (n - 185) % 65;
        mc.options.keyUp.setDown(n >= 185 && n < 705 && t >= 6 && t < 25);
        mc.options.keyDown.setDown(n >= 185 && n < 705 && t >= 32 && t < 51);
        if (lastShot != n
                && (n == 66 || n == 115 || n == 140 || n == 173 || n == 726 || n == 750 || n == 779
                        || n == 805 || n == 830 || n == 855 || n == 880)) {
            lastShot = n;
            Screenshot.grab(
                    mc.gameDirectory,
                    "floor-" + n + ".png",
                    mc.getMainRenderTarget(),
                    System.out::println);
        }
    }

    static void tick(ServerLevel l, ServerPlayer pl, int n) {
        if (n == 31) {
            pl.teleportTo(l, -19, -44, -28, -36, 28);
        }
        if (n == 90) {
            pl.teleportTo(l, -6.5, -56.6, -16, -110, 23);
        }
        if (n == 120) {
            pl.teleportTo(l, -8, -54.4, 0.5, -90, 20);
        }
        if (n == 145) {
            Loop06.report("station");
            for (var car : Loop06.train.carriages) {
                var e = car.anyAvailableEntity();
                for (var b : e.getContraption().getBlocks().values()) {
                    if (b.state().is(Trains.DOOR.get())) {
                        var point = e.toGlobalVector(Vec3.atCenterOf(b.pos()), 1);
                        System.out.println(
                                (point.x < 0 ? "PLATFORM door " : "OUTSIDE door ")
                                        + point
                                        + " "
                                        + b.state().getValue(DoorBlock.OPEN));
                    }
                }
            }
            pl.teleportTo(l, -6.5, -56.6, 16.5, -66, 23);
        }
        if (n >= 185 && n < 705) {
            int i = (n - 185) / 65, t = (n - 185) % 65;
            if (t == 0) {
                pl.setGameMode(GameType.SURVIVAL);
                pl.teleportTo(l, -4.5, -57, doors[i] + .5, -90, 0);
            }
            if (t % 3 == 0) {
                System.out.println(
                        "WALK " + i + " " + t + " " + pl.getX() + " " + pl.getY() + " "
                                + pl.getZ());
            }
        }
        if (n == 705) {
            pl.setGameMode(GameType.SPECTATOR);
            pl.teleportTo(l, -4.8, -57, -3, -90, 17);
        }
        if (n == 730) {
            pl.teleportTo(l, -13, -50, 24, -148, 22);
        }
        if (n == 755) {
            pl.teleportTo(l, -4.8, -57, 4, -90, 17);
        }
        if (n == 785) {
            pl.teleportTo(l, -1.3, -57, -16.5, -90, 45);
        }
        if (n == 810) {
            pl.teleportTo(l, -1.3, -57, -3.5, -90, 45);
        }
        if (n == 835) {
            pl.teleportTo(l, -1.3, -57, 4.5, -90, 45);
        }
        if (n == 860) {
            pl.teleportTo(l, -1.3, -57, 17.5, -90, 45);
        }
        if (n == 890) {
            BerPhoto.finished = true;
        }
    }
}
