package dk.trains.wagon.infrastructure;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.material.Fluids;

final class PortalRun extends Loop06 {
    private static volatile int photo;
    private static int captured;
    private static int turn;
    private static boolean split;
    private static boolean returnSplit;
    private static boolean returning;

    static void client(Minecraft mc, int n) {
        if (photo > captured) {
            captured = photo;
            Screenshot.grab(
                    mc.gameDirectory,
                    "portal-" + captured + ".png",
                    mc.getMainRenderTarget(),
                    System.out::println);
        }
    }

    private static void frame(ServerLevel level) {
        for (int chunk = -11; chunk <= 8; chunk++) {
            for (int x = -1; x <= 0; x++) {
                level.setChunkForced(x, chunk, true);
            }
        }
        for (int z = -155; z <= 100; z++) {
            for (int x = -5; x <= 5; x++) {
                for (int y = 0; y <= 8; y++) {
                    level.setBlock(base.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
                }
            }
        }
        for (int y = -1; y <= 7; y++) {
            for (int x = -4; x <= 4; x++) {
                if (y == -1 || y == 7 || Math.abs(x) == 4) {
                    level.setBlockAndUpdate(
                            base.offset(x, y, 0), Blocks.OBSIDIAN.defaultBlockState());
                }
            }
        }
        var state =
                Blocks.NETHER_PORTAL
                        .defaultBlockState()
                        .setValue(NetherPortalBlock.AXIS, Direction.Axis.X);
        for (int y = 0; y < 7; y++) {
            for (int x = -3; x <= 3; x++) {
                level.setBlock(base.offset(x, y, 0), state, 2);
            }
        }
    }

    private static void verify(ServerLevel level, String phase) {
        if (train.carriages.size() != 2) {
            throw new IllegalStateException("carriage count");
        }
        for (var car : train.carriages) {
            var e = car.anyAvailableEntity();
            if (e == null || e.level() != level || !e.isAlive()) {
                throw new IllegalStateException("wrong carriage dimension " + phase);
            }
        }
        var manager = train.carriages.getLast().storage;
        int types = 0;
        for (var item : manager.getAllItemStorages().values()) {
            if (item instanceof Goods.Load goods) {
                if (goods.getSlots() != TrainConfig.slots() / 4) {
                    throw new IllegalStateException("slots");
                }
                for (int slot = 0; slot < goods.getSlots(); slot++) {
                    var stack = goods.getStackInSlot(slot);
                    if (!stack.is(Items.DIAMOND) || stack.getCount() != 64) {
                        throw new IllegalStateException("goods");
                    }
                }
                types |= 1;
            } else if (item instanceof Bin.Load bin) {
                var stack = bin.getStackInSlot(0);
                if (!stack.is(Items.STONE) || stack.getCount() != TrainConfig.bulk() / 4) {
                    throw new IllegalStateException("bin");
                }
                types |= 2;
            } else if (item instanceof Battery.Load cell) {
                if (cell.getEnergyStored() != TrainConfig.energy() / 4) {
                    throw new IllegalStateException("FE");
                }
                types |= 4;
            }
        }
        var fluid = manager.getFluids().getFluidInTank(0);
        if (fluid.getFluid() != Fluids.WATER
                || fluid.getAmount() != TrainConfig.fluid() / 4
                || types != 7
                || manager.getFluids().getTanks() != 1
                || manager.getAllItemStorages().size() != 3) {
            throw new IllegalStateException("cargo contents " + phase + " " + types);
        }
        System.out.println(
                "PORTAL verified "
                        + phase
                        + " "
                        + level.dimension().location()
                        + " "
                        + train.id
                        + " diamonds="
                        + (TrainConfig.slots() / 4 * 64)
                        + " stone="
                        + (TrainConfig.bulk() / 4)
                        + " water_mB="
                        + fluid.getAmount()
                        + " FE="
                        + (TrainConfig.energy() / 4));
    }

    static void tick(ServerLevel l, ServerPlayer pl, int n) throws Exception {
        var nether = l.getServer().getLevel(Level.NETHER);
        var track = (TrackBlock) AllBlocks.TRACK.get();
        if (n == 10) {
            base = new BlockPos(0, 90, 0);
            frame(l);
            frame(nether);
            pl.teleportTo(l, 14, 97, 20, 145, 15);
        }
        if (n == 25) {
            for (int z = 98; z >= 1; z--) {
                line(l, track, 0, z, true, false);
            }
        }
        if (n == 48) {
            var entrance = l.getBlockState(base.south());
            if (!entrance.is(track) || !entrance.getValue(TrackBlock.SHAPE).isPortal()) {
                throw new IllegalStateException("no portal entry " + entrance);
            }
            BlockPos exit = null;
            for (var pos : BlockPos.betweenClosed(base.offset(-4, 0, -1), base.offset(4, 6, -1))) {
                if (nether.getBlockState(pos).is(track)) {
                    exit = pos.immutable();
                }
            }
            if (exit == null) {
                throw new IllegalStateException("no portal exit");
            }
            System.out.println("PORTAL connected " + entrance + " exit " + exit);
            for (int z = 1; z <= 150; z++) {
                nether.setBlockAndUpdate(
                        exit.north(z),
                        track.defaultBlockState().setValue(TrackBlock.SHAPE, TrackShape.ZO));
            }
            pl.setGameMode(GameType.CREATIVE);
            Yard.place(l, pl, 0, 0, 36, true);
            Yard.place(l, pl, 1, 0, 57, false);
            pl.setGameMode(GameType.SPECTATOR);
            pl.teleportTo(l, 14, 97, 20, 145, 15);
            var p = base.offset(4, 1, 38);
            l.setBlockAndUpdate(p, createStation().defaultBlockState());
            stop = (StationBlockEntity) l.getBlockEntity(p);
            var tag = new CompoundTag();
            tag.put("TargetTrack", NbtUtils.writeBlockPos(base.south(38).subtract(p)));
            tag.putBoolean("TargetDirection", true);
            tag.putBoolean("Ortho", true);
            stop.edgePoint.read(tag, l.registryAccess(), false);
            stop.notifyUpdate();
        }
        if (n == 110) {
            assemble(l, pl.getUUID());
        }
        if (n == 140) {
            verify(l, "before");
            train.leaveStation();
        }
        if (n < 145) {
            return;
        }
        if (train.derailed || train.graph == null || n > 1050) {
            throw new IllegalStateException("portal travel " + n);
        }
        var head = train.carriages.getFirst().anyAvailableEntity();
        var tail = train.carriages.getLast().anyAvailableEntity();
        if (n % 20 == 0) {
            System.out.println("PORTAL tick " + n + " head=" + head + " tail=" + tail);
        }
        if (head != null && tail != null && head.level() != tail.level()) {
            if (!returning && !split) {
                split = true;
                photo = 1;
            }
            if (returning && !returnSplit) {
                returnSplit = true;
                photo = 3;
            }
        }
        if (!returning
                && tail != null
                && tail.level() == nether
                && tail.getZ() < -25
                && turn == 0) {
            verify(nether, "outbound");
            if (!split) {
                throw new IllegalStateException("no split");
            }
            turn = n;
            pl.teleportTo(nether, 12, 96, -10, 150, 12);
        }
        if (turn > 0 && n == turn + 35) {
            photo = 2;
        }
        if (turn > 0 && n >= turn + 60) {
            returning = true;
        }
        if (returning && head != null && head.level() == l && head.getZ() > 26) {
            if (!returnSplit) {
                throw new IllegalStateException("no return split");
            }
            verify(l, "return");
            System.out.println("PORTAL ROUNDTRIP OK " + n);
            java.nio.file.Files.writeString(
                    java.nio.file.Path.of("portal.ok"), train.id.toString());
            BerPhoto.finished = true;
        }
        train.manualTick = true;
        train.speed =
                train.targetSpeed = BerPhoto.finished ? 0 : returning ? -.4 : turn == 0 ? .4 : 0;
    }
}
