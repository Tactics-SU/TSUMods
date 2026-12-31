package dk.trains.wagon.infrastructure.client;

import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;

import dk.trains.wagon.infrastructure.Engine;
import dk.trains.wagon.infrastructure.Layout;
import dk.trains.wagon.infrastructure.LitEngine;
import dk.trains.wagon.infrastructure.TrainLights;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.lighting.LayerLightEventListener;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

public final class MovingLights {
    private static final class Lamp {
        final Vec3 local, sensor, aim;
        final int power;
        boolean lit;

        Lamp(BlockPos pos, int power, int rise, Vec3 aim) {
            local = Vec3.atCenterOf(pos);
            sensor = Vec3.atCenterOf(pos.above(rise));
            this.power = power;
            this.aim = aim;
        }
    }

    private static final WeakHashMap<Contraption, List<Lamp>> mounts = new WeakHashMap<>();
    private static LayerLightEventListener engine;
    private static Long2IntOpenHashMap lights = new Long2IntOpenHashMap();
    private static Long2IntOpenHashMap next = new Long2IntOpenHashMap();

    // Only the active client world's block light layer reads this map. The integrated
    // server and Create's virtual worlds each have their own light engine.
    public static int emission(Object layer, long pos, int original) {
        return layer == engine ? Math.max(original, lights.get(pos)) : original;
    }

    private static List<Lamp> find(Contraption train) {
        List<Lamp> result = new ArrayList<>();
        for (var info : train.getBlocks().values()) {
            var state = info.state();
            if (!(state.getBlock() instanceof LitEngine body)) {
                continue;
            }
            int cell = Engine.cell(state);
            int power = TrainLights.power(body.stock, cell);
            if (power == 0) {
                continue;
            }
            Vec3 aim =
                    power == 15
                            ? Vec3.atCenterOf(
                                    info.pos()
                                            .relative(state.getValue(Engine.BACK).getOpposite(), 7))
                            : null;
            result.add(new Lamp(info.pos(), power, body.stock.top + 1 - cell / Layout.AREA, aim));
        }
        return result;
    }

    private static void add(BlockPos pos, int power) {
        long key = pos.asLong();
        next.put(key, Math.max(next.get(key), power));
    }

    public static void tick(ClientTickEvent.Post event) {
        var world = Minecraft.getInstance().level;
        var layer =
                world == null ? null : world.getLightEngine().getLayerListener(LightLayer.BLOCK);
        if (layer != engine) {
            lights.clear();
            mounts.clear();
            engine = layer;
        }
        if (world == null || Minecraft.getInstance().isPaused()) {
            return;
        }
        next.clear();
        for (var entity : world.entitiesForRendering()) {
            if (!(entity instanceof CarriageContraptionEntity car) || !car.isAlive()) {
                continue;
            }
            var train = car.getContraption();
            if (train == null || train.getBlocks().isEmpty()) {
                continue;
            }
            for (var lamp : mounts.computeIfAbsent(train, MovingLights::find)) {
                var origin = car.toGlobalVector(lamp.local, 1);
                var pos = BlockPos.containing(origin);
                if (!world.hasChunkAt(pos) || world.getBlockState(pos).isSolidRender(world, pos)) {
                    continue;
                }
                if (lamp.power != 8) {
                    var sensor = BlockPos.containing(car.toGlobalVector(lamp.sensor, 1));
                    lamp.lit = TrainLights.dark(world, sensor, lamp.lit);
                    if (!lamp.lit) {
                        continue;
                    }
                }
                add(pos, lamp.power);
                if (lamp.aim == null) {
                    continue;
                }
                var end = car.toGlobalVector(lamp.aim, 1);
                if (!world.hasChunkAt(BlockPos.containing(end))) {
                    continue;
                }
                var hit =
                        world.clip(
                                new ClipContext(
                                        origin,
                                        end,
                                        ClipContext.Block.VISUAL,
                                        ClipContext.Fluid.NONE,
                                        car));
                var target =
                        hit.getType() == HitResult.Type.MISS
                                ? BlockPos.containing(end)
                                : hit.getBlockPos().relative(hit.getDirection());
                if (!world.getBlockState(target).isSolidRender(world, target)) {
                    add(target, 12);
                }
            }
        }
        var previous = lights;
        lights = next;
        next = previous;
        // Recompute only changed cells. A chunk-light packet may also replace a stationary lamp.
        for (long key : previous.keySet()) {
            if (!lights.containsKey(key)) {
                layer.checkBlock(BlockPos.of(key));
            }
        }
        for (long key : lights.keySet()) {
            int power = lights.get(key);
            var pos = BlockPos.of(key);
            if (previous.get(key) != power || layer.getLightValue(pos) < power) {
                layer.checkBlock(pos);
            }
        }
    }
}
