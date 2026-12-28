package dk.blueprint;

import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;

import java.io.*;
import java.util.*;

/** BG2 передаёт ArrayList между копированием, поворотом и сохранением мира.
 * Дополнительный список дуг принадлежит конкретной копии, без глобальной карты UUID. */
public final class RailPlan extends ArrayList<StatePos> {
    static final String KEY = "blueprint_tracks_v1";
    static final int LIMIT = 512;
    final List<Arc> arcs;

    record End(BlockPos pos, Vec3 offset, Vec3 axis, Vec3 normal) {
        End rotate() {
            return new End(pos.rotate(Rotation.CLOCKWISE_90), turn(offset), turn(axis), turn(normal));
        }

        private static Vec3 turn(Vec3 v) {
            return new Vec3(-v.z, v.y, v.x);
        }

        void write(DataOutput out) throws IOException {
            out.writeLong(pos.asLong());
            for (var v : List.of(offset, axis, normal)) {
                out.writeDouble(v.x);
                out.writeDouble(v.y);
                out.writeDouble(v.z);
            }
        }

        static End read(DataInput in) throws IOException {
            var end = new End(BlockPos.of(in.readLong()), vector(in), vector(in), vector(in));
            if (!(end.offset.lengthSqr() <= 4 && unit(end.axis) && unit(end.normal)))
                throw new IOException("Invalid track geometry");
            return end;
        }

        private static boolean unit(Vec3 v) {
            return Math.abs(v.lengthSqr() - 1) < .001;
        }

        private static Vec3 vector(DataInput in) throws IOException {
            return new Vec3(in.readDouble(), in.readDouble(), in.readDouble());
        }
    }

    record Arc(End a, End b, String material, boolean girder, int smoothA, int smoothB) {
        Arc rotate() {
            return new Arc(a.rotate(), b.rotate(), material, girder, smoothA, smoothB);
        }
    }

    RailPlan(ArrayList<StatePos> cells, List<Arc> arcs) {
        super(cells);
        this.arcs = List.copyOf(arcs);
    }

    public static ArrayList<StatePos> inherit(ArrayList<StatePos> source, ArrayList<StatePos> cells) {
        return source instanceof RailPlan plan ? new RailPlan(cells, plan.arcs) : cells;
    }

    public static ArrayList<StatePos> rotate(ArrayList<StatePos> source, ArrayList<StatePos> cells) {
        if (!(source instanceof RailPlan plan)) return cells;
        return new RailPlan(cells, plan.arcs.stream().map(Arc::rotate).toList());
    }

    public static void save(ArrayList<StatePos> cells, CompoundTag tag) {
        if (!(cells instanceof RailPlan plan) || plan.arcs.isEmpty()) return;
        try {
            var buffer = new ByteArrayOutputStream();
            var out = new DataOutputStream(buffer);
            out.writeShort(plan.arcs.size());
            for (var arc : plan.arcs) {
                arc.a.write(out);
                arc.b.write(out);
                out.writeUTF(arc.material);
                out.writeBoolean(arc.girder);
                out.writeInt(arc.smoothA);
                out.writeInt(arc.smoothB);
            }
            tag.putByteArray(KEY, buffer.toByteArray());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static ArrayList<StatePos> load(CompoundTag tag, ArrayList<StatePos> cells) {
        if (!tag.contains(KEY) || !Rails.enabled()) return cells;
        try {
            return decode(tag.getByteArray(KEY), cells);
        } catch (IOException invalid) {
            return cells;
        }
    }

    static ArrayList<StatePos> decode(byte[] bytes, ArrayList<StatePos> cells) throws IOException {
        var in = new DataInputStream(new ByteArrayInputStream(bytes));
        int size = in.readUnsignedShort();
        if (size > LIMIT) throw new IOException("Too many track curves");
        var tracks = new HashMap<BlockPos, StatePos>();
        for (var cell : cells) if (Rails.track(cell.state)) tracks.put(cell.pos, cell);
        var arcs = new ArrayList<Arc>();
        var seen = new HashSet<Set<BlockPos>>();
        for (int i = 0; i < size; i++) {
            var a = End.read(in);
            var b = End.read(in);
            var arc = new Arc(a, b, in.readUTF(), in.readBoolean(), in.readInt(), in.readInt());
            if (a.pos.equals(b.pos) || a.pos.distSqr(b.pos) > 256 * 256
                    || arc.material.length() > 256 || Math.abs((long) arc.smoothA) > 1024
                    || Math.abs((long) arc.smoothB) > 1024 || !seen.add(Set.of(a.pos, b.pos)))
                throw new IOException("Invalid track connection");
            // A filtered or removed endpoint also removes its curve.
            if (tracks.containsKey(a.pos) && tracks.containsKey(b.pos)
                    && Rails.valid(arc, tracks.get(a.pos).state, tracks.get(b.pos).state))
                arcs.add(arc);
        }
        if (in.available() != 0) throw new IOException("Trailing track data");
        return arcs.isEmpty() ? cells : new RailPlan(cells, arcs);
    }
}
