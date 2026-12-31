package dk.trains.wagon.infrastructure;

import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.TrackBlock;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;

final class LongRun extends Loop06 {
    static final Train[] fleetTest = new Train[2];
    static final StationBlockEntity[] stations = new StationBlockEntity[2];
    static int photo;

    static void client(Minecraft mc, int n) {
        if (n % 20 < 4) {
            System.out.println("RUN FPS " + n + " " + mc.getFps());
        }
        if (n > 255 && photo == 0 || n > 535 && photo == 1) {
            Screenshot.grab(
                    mc.gameDirectory,
                    "run-" + (++photo) + ".png",
                    mc.getMainRenderTarget(),
                    System.out::println);
        }
    }

    static void tick(ServerLevel l, ServerPlayer pl, int n) throws Exception {
        if (n == 10) {
            base = new BlockPos(0, -59, 0);
            for (int z = -31; z <= 16; z++) {
                for (int x = -1; x <= 1; x++) {
                    l.setChunkForced(x, z, true);
                }
            }
            pl.teleportTo(l, 38, -30, 42, 133, 26);
        }
        for (int k = 0; k < 2; k++) {
            int t = n - 280 * k, x = 12 * k;
            if (t == 30) {
                pl.setGameMode(GameType.CREATIVE);
                var track =
                        (TrackBlock)
                                BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:track"));
                for (int z = -470; z <= 238; z++) {
                    line(l, track, x, z, true, false);
                }
            }
            if (t >= 35 && t < 55) {
                Yard.place(l, pl, t - 35, x, -210 + 21 * (t - 35), t == 35);
            }
            if (t == 56) {
                pl.setGameMode(GameType.SPECTATOR);
                pl.teleportTo(l, 38, -30, 42, 133, 26);
                var p = base.offset(x + 4, 1, -208);
                l.setBlockAndUpdate(p, createStation().defaultBlockState());
                var station = stations[k] = (StationBlockEntity) l.getBlockEntity(p);
                var tag = new CompoundTag();
                tag.put("TargetTrack", NbtUtils.writeBlockPos(base.offset(x, 0, -208).subtract(p)));
                tag.putBoolean("TargetDirection", true);
                tag.putBoolean("Ortho", true);
                station.edgePoint.read(tag, l.registryAccess(), false);
                station.notifyUpdate();
            }
            if (t == 110) {
                stop = stations[k];
                assemble(l, pl.getUUID());
                fleetTest[k] = train;
            }
            if (t == 140) {
                fleetTest[k].leaveStation();
            }
            if (t >= 145) {
                var run = fleetTest[k];
                if (run.derailed || run.graph == null) {
                    throw new IllegalStateException("derailed");
                }
                run.manualTick = true;
                run.speed = run.targetSpeed = .32;
                if (t == 150 || t == 270 || t == 545) {
                    System.out.println(
                            "RUN cars="
                                    + (k + 1) * 20
                                    + " tick="
                                    + n
                                    + " head="
                                    + run.carriages
                                            .getFirst()
                                            .getLeadingPoint()
                                            .getPosition(run.graph)
                                    + " ms="
                                    + l.getServer().getAverageTickTimeNanos() / 1e6);
                }
            }
        }
        if (n >= 565) {
            BerPhoto.finished = true;
        }
    }
}
