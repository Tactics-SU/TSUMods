package dk.trains.wagon.infrastructure;

import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleEntry;
import com.simibubi.create.content.trains.schedule.condition.ScheduledDelay;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import com.simibubi.create.content.trains.station.StationBlockEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.phys.Vec3;

import java.util.List;

final class Burner extends Loop06 {
    static StationBlockEntity other;
    static boolean reached;
    static int returned;

    static void destination(ServerLevel level, BlockPos origin) {
        var p = origin.offset(-46, 1, 16);
        level.setBlockAndUpdate(p, createStation().defaultBlockState());
        other = (StationBlockEntity) level.getBlockEntity(p);
        var tag = new CompoundTag();
        tag.put("TargetTrack", NbtUtils.writeBlockPos(origin.offset(-42, 0, 16).subtract(p)));
        tag.putBoolean("TargetDirection", false);
        tag.putBoolean("Ortho", true);
        other.edgePoint.read(tag, level.registryAccess(), false);
        other.notifyUpdate();
    }

    static ScheduleEntry visit(String station) {
        var to = new DestinationInstruction();
        to.getData().putString("Text", station);
        var wait = new ScheduledDelay();
        wait.getData().putInt("Value", 1);
        return new ScheduleEntry(to, List.of(List.of(wait)));
    }

    static void test(ServerLevel level, ServerPlayer pl, int n) {
        if (n < 95) {
            return;
        }
        var cab = train.carriages.getFirst().anyAvailableEntity();
        if (n == 95) {
            report("auto");
            if (!cab.checkConductors().getFirst() || !cab.getPassengers().isEmpty()) {
                throw new IllegalStateException("Missing forward burner conductor");
            }
            other.getStation().name = "East";
            stop.getStation().name = "Home";
        }
        if (n == 135) {
            train.runtime.setSchedule(
                    new Schedule(List.of(visit("East"), visit("Home")), false, 0), false);
            System.out.println("AUTO schedule assigned");
        }
        if (n % 20 == 0) {
            System.out.println(
                    "AUTO "
                            + n
                            + " speed="
                            + train.speed
                            + " station="
                            + (train.getCurrentStation() == null
                                    ? "-"
                                    : train.getCurrentStation().name)
                            + " conductor="
                            + train.hasForwardConductor());
        }
        if (n % 2 == 0) {
            var desk =
                    cab.getContraption().getBlocks().values().stream()
                            .filter(b -> b.state().is(Trains.CONSOLE.get()))
                            .findFirst()
                            .orElseThrow()
                            .pos();
            var center = Vec3.atCenterOf(desk);
            var view = cab.toGlobalVector(center.add(1.38, 1.12, 1.83), 1);
            var target = cab.toGlobalVector(center.add(0, .15, .46), 1);
            Trip.camera(level, pl, view.x, view.y, view.z, target.x, target.y, target.z);
        }
        if (tram && (n == 120 || n == 200 || n == returned + 25 && returned > 0)) {
            int open = 0;
            for (var info : cab.getContraption().getBlocks().values()) {
                if (info.state().is(Trains.SERVICE.get())
                        && info.state().getValue(DoorBlock.OPEN)) {
                    throw new IllegalStateException("Cab door opened automatically");
                }
                if (!info.state().is(Trains.DOOR.get())) {
                    continue;
                }
                boolean left = cab.toGlobalVector(Vec3.atCenterOf(info.pos()), 1).x < 0;
                if (info.state().getValue(DoorBlock.OPEN)) {
                    if (n == 200 || !left) {
                        throw new IllegalStateException("tram door side");
                    }
                    open++;
                }
            }
            System.out.println(
                    "TRAM doors "
                            + n
                            + " open="
                            + open
                            + " seats="
                            + cab.getContraption().getSeats().size());
            if (open != (n == 200 ? 0 : 8) || cab.getContraption().getSeats().size() != 8) {
                throw new IllegalStateException("tram door / seat count");
            }
        }
        if (tram && n < 115) {
            Trip.camera(level, pl, -8.5, -54, -21, 0, -55.6, -14);
        }
        if (tram && n >= 115 && n < 135) {
            Trip.camera(level, pl, -14, -52, -25, 0, -55.6, -10);
        }
        if (tram && returned > 0) {
            Trip.camera(level, pl, -6, -54.4, -16, 0, -55.7, -18);
        }
        if (train.getCurrentStation() == other.getStation()) {
            reached = true;
        }
        if (reached
                && returned == 0
                && train.getCurrentStation() == stop.getStation()
                && Math.abs(train.speed) < .001) {
            returned = n;
            System.out.println("AUTO returned " + n);
        }
        if (returned > 0 && n > returned + 30) {
            BerPhoto.finished = true;
        }
        if (n > 1550 || n == 340 && !reached && train.getCurrentStation() == stop.getStation()) {
            throw new IllegalStateException("Schedule stalled");
        }
    }
}
