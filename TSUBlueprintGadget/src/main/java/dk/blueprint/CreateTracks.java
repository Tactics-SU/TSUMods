package dk.blueprint;

import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.simibubi.create.content.trains.track.*;

import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.network.chat.Component;

import java.util.*;

final class CreateTracks {
    static boolean track(BlockState state) {
        return state.getBlock() instanceof TrackBlock;
    }

    private static RailPlan.End end(BezierConnection curve, BlockPos origin, boolean first) {
        BlockPos pos = curve.bePositions.get(first);
        return new RailPlan.End(pos.subtract(origin), curve.starts.get(first).subtract(pos.getCenter()),
                curve.axes.get(first), curve.normals.get(first));
    }

    static RailPlan capture(ServerPlayer player, BlockPos origin, ArrayList<StatePos> cells) {
        var tracks = new HashMap<BlockPos, StatePos>();
        var fake = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:fake_track"));
        for (var cell : cells) {
            if (cell.state.is(fake)) cell.state = Blocks.AIR.defaultBlockState();
            if (track(cell.state)) tracks.put(origin.offset(cell.pos), cell);
        }
        var arcs = new ArrayList<RailPlan.Arc>();
        for (var entry : tracks.entrySet()) {
            var cell = entry.getValue();
            if (!cell.state.getValue(TrackBlock.HAS_BE)) continue;
            if (!(player.level().getBlockEntity(entry.getKey()) instanceof TrackBlockEntity te))
                continue;
            for (var c : te.getConnections().values()) {
                if (!c.primary || !tracks.containsKey(c.getKey())) continue;
                var arc = new RailPlan.Arc(end(c, origin, true), end(c, origin, false),
                        c.getMaterial().id.toString(), c.hasGirder,
                        c.smoothing == null ? 0 : c.smoothing.getFirst(),
                        c.smoothing == null ? 0 : c.smoothing.getSecond(),
                        RailPlan.Grade.from(c.write(entry.getKey())));
                if (arcs.size() == RailPlan.LIMIT) {
                    player.displayClientMessage(Component.translatable(
                            "blueprint_gadget.rails_limit", RailPlan.LIMIT), false);
                    return new RailPlan(cells, arcs);
                }
                arcs.add(arc);
            }
        }
        return arcs.isEmpty() ? null : new RailPlan(cells, arcs);
    }

    static boolean valid(RailPlan.Arc arc, BlockState a, BlockState b) {
        var id = ResourceLocation.tryParse(arc.material());
        if (id == null || !TrackMaterial.ALL.containsKey(id)) return false;
        if (!a.getValue(TrackBlock.HAS_BE) || !b.getValue(TrackBlock.HAS_BE)) return false;
        // Codes may be supplied by another player. Only accept the track's real directions.
        if (!aligned(arc.a(), a) || !aligned(arc.b(), b)) return false;
        var curve = curve(arc, BlockPos.ZERO);
        // A missing or incompatible Long Tracks must not silently change the route.
        if (arc.grade() != null && !arc.grade().equals(RailPlan.Grade.from(curve.write(BlockPos.ZERO))))
            return false;
        return curve.getLength() > .1 && curve.getLength() <= 512
                && curve.getHandleLength() <= 512 && curve.getTrackItemCost() > 0;
    }

    private static boolean aligned(RailPlan.End end, BlockState state) {
        if (end.normal().y <= 0 || Math.abs(end.offset().y) > 1.5) return false;
        var horizontal = end.axis().multiply(1, 0, 1).normalize();
        if (horizontal.lengthSqr() < .9) return false;
        return state.getValue(TrackBlock.SHAPE).getAxes().stream()
                .map(axis -> axis.multiply(1, 0, 1).normalize())
                .anyMatch(axis -> Math.abs(axis.dot(horizontal)) > .99999);
    }

    static BezierConnection curve(RailPlan.Arc arc, BlockPos origin) {
        var a = arc.a();
        var b = arc.b();
        var from = origin.offset(a.pos());
        var to = origin.offset(b.pos());
        var curve = new BezierConnection(
                Couple.create(from, to),
                Couple.create(from.getCenter().add(a.offset()), to.getCenter().add(b.offset())),
                Couple.create(a.axis(), b.axis()), Couple.create(a.normal(), b.normal()),
                true, arc.girder(), TrackMaterial.ALL.get(ResourceLocation.parse(arc.material())));
        if (arc.smoothA() != 0 || arc.smoothB() != 0)
            curve.smoothing = Couple.create(arc.smoothA(), arc.smoothB());
        if (arc.grade() == null) return curve;
        // Let Long Tracks rebuild its profile before Create resolves length and cost.
        var tag = curve.write(from);
        arc.grade().apply(tag);
        return new BezierConnection(tag, from);
    }

    static BlockState girder() {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:metal_girder")).defaultBlockState();
    }
}
