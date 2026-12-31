package dk.trains.wagon.infrastructure;

import com.mrh0.createaddition.blocks.portable_energy_interface.PortableEnergyInterfaceBlockEntity;
import com.mrh0.createaddition.blocks.portable_energy_interface.PortableEnergyInterfaceMovement;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

final class FeCheck {
    private record Port(
            BlockPos pos,
            int row,
            int section,
            PortableEnergyInterfaceBlockEntity station,
            IEnergyStorage energy) {}

    static int[] run(
            GameTestHelper h, Contraption train, BlockPos first, Stock stock, Direction back) {
        var level = h.getLevel();

        var movement = new PortableEnergyInterfaceMovement();
        int count = stock.cells();
        int expectedCapacity = TrainConfig.energy() / count;
        var cells = train.getStorage().getAllItemStorages();
        var expected = new int[count];
        var ports = new ArrayList<Port>();
        var contexts = new ArrayList<MovementContext>();
        var axis = back.getNormal();

        h.assertTrue(cells.size() == count, "cell count");
        for (var value : cells.values()) {
            var cell = (Battery.Load) value;
            int capacity = expectedCapacity;
            h.assertTrue(
                    cell.receiveEnergy(-1, false) == 0 && cell.extractEnergy(1, false) == 0,
                    "empty cell");
            int transfer = Math.min(TrainConfig.transfer(Integer.MAX_VALUE), capacity);
            h.assertTrue(cell.receiveEnergy(Integer.MAX_VALUE, false) == transfer, "charge limit");
            h.assertTrue(
                    cell.extractEnergy(Integer.MAX_VALUE, false) == transfer
                            && cell.getEnergyStored() == 0,
                    "discharge limit");
            if (transfer == capacity) {
                cell.receiveEnergy(capacity, false);
                h.assertTrue(cell.receiveEnergy(1, false) == 0, "overcharge");
                cell.extractEnergy(capacity, false);
            }
        }
        {
            for (var b : train.getBlocks().values()) {
                if (b.state().is(Battery.port())) {
                    var dir = b.state().getValue(DirectionalBlock.FACING);
                    int row = b.pos().getX() * axis.getX() + b.pos().getZ() * axis.getZ() + 3;
                    h.assertTrue(Set.of(2, 7, 12, 17).contains(row), "FE row " + row);
                    var pos = first.offset(b.pos()).relative(dir, 2);
                    h.assertTrue(level.isEmptyBlock(pos), "station occupied " + pos);
                    level.setBlockAndUpdate(
                            pos, b.state().setValue(DirectionalBlock.FACING, dir.getOpposite()));
                    var station = (PortableEnergyInterfaceBlockEntity) level.getBlockEntity(pos);
                    var ctx = new MovementContext(level, b, train);
                    ctx.position =
                            Vec3.atCenterOf(first.offset(b.pos()))
                                    .add(movement.getActiveAreaOffset(ctx));
                    contexts.add(ctx);
                    ctx.motion = Vec3.ZERO;
                    ctx.rotation = v -> v;
                    movement.visitNewPosition(ctx, BlockPos.containing(ctx.position));
                    h.assertTrue(
                            ctx.data.contains("WorkingPos"), "PEI handshake " + dir + " " + pos);
                    for (int t = 0; t < 12 && !station.canTransfer(); t++) {
                        station.tick();
                    }
                    h.assertTrue(station.canTransfer(), "PEI failed to extend");
                    var cap = level.getCapability(Capabilities.EnergyStorage.BLOCK, pos, dir);
                    h.assertTrue(
                            cap != null && cap.getMaxEnergyStored() == expectedCapacity,
                            "station FE capability");
                    ports.add(new Port(pos, row, row * count / 20, station, cap));
                }
            }
        }
        h.assertTrue(ports.size() == 12, "expected 12 interfaces");
        for (var p : ports) {
            int amount = p.row + 10;
            h.assertTrue(p.energy.receiveEnergy(amount, true) == amount, "simulate charge");
            verify(h, ports, expected);
            h.assertTrue(p.energy.receiveEnergy(amount, false) == amount, "charge");
            expected[p.section] += amount;
            verify(h, ports, expected);
        }
        for (int tick = 0; tick < 10; tick++) {
            for (var p : ports) {
                boolean drain = (p.section % 2 == 0);
                if (drain) {
                    h.assertTrue(p.energy.extractEnergy(1, true) == 1, "simulate drain");
                    verify(h, ports, expected);
                    h.assertTrue(p.energy.extractEnergy(1, false) == 1, "drain");
                } else {
                    h.assertTrue(p.energy.receiveEnergy(1, false) == 1, "charge");
                }
                expected[p.section] += drain ? -1 : 1;
                verify(h, ports, expected);
            }
            for (var p : ports) {
                p.station.tick();
            }
        }
        movement.reset(contexts.getFirst());
        var stale = ports.getFirst().energy;
        h.assertTrue(
                stale.receiveEnergy(1, false) == 0 && stale.extractEnergy(1, false) == 0,
                "stale FE connection");
        for (var p : ports) {
            for (int t = 0; t < 500 && p.station.canTransfer(); t++) {
                p.station.tick();
            }
            h.assertTrue(
                    !p.station.canTransfer()
                            && p.energy.receiveEnergy(1, false) == 0
                            && p.energy.extractEnergy(1, false) == 0,
                    "transfer after timeout");
            level.removeBlock(p.pos, false);
        }
        System.out.println(
                "FE OK " + stock + " " + back + " 12 ports " + Arrays.toString(expected));
        return expected;
    }

    private static void verify(GameTestHelper h, List<Port> ports, int[] expected) {
        for (var p : ports) {
            h.assertTrue(
                    p.energy.getEnergyStored() == expected[p.section],
                    "section leak row "
                            + p.row
                            + " expected "
                            + expected[p.section]
                            + " got "
                            + p.energy.getEnergyStored());
        }
    }
}
