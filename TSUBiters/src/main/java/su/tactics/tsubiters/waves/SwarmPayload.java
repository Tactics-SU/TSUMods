package su.tactics.tsubiters.waves;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Objects;
import net.minecraft.network.Utf8String;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.handling.IPayloadHandler;
import net.neoforged.neoforge.network.registration.HandlerThread;
import su.tactics.tsubiters.TSUBiters;
import static su.tactics.tsubiters.waves.SwarmMap.*;

/** A complete replacement of one player's map layer; no client or map-mod linkage. */
public record SwarmPayload(long sequence, Mode mode, Frame frame) implements CustomPacketPayload {
    public static final Type<SwarmPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(TSUBiters.ID, "swarm_map"));
    public static final StreamCodec<ByteBuf, SwarmPayload> CODEC = StreamCodec.ofMember(SwarmPayload::write, SwarmPayload::read);
    private static final int DIMENSION_LIMIT = 256, STATE_LIMIT = 32;
    private static volatile IPayloadHandler<SwarmPayload> clientHandler = (payload, context) -> {};

    public SwarmPayload {
        if (sequence <= 0) throw new IllegalArgumentException("Swarm sequence must be positive");
        Objects.requireNonNull(mode);
        Objects.requireNonNull(frame);
        if (mode == Mode.OFF && (!frame.dots().isEmpty() || !frame.dimension().isEmpty()))
            throw new IllegalArgumentException("OFF must be an unscoped empty frame");
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").executesOn(HandlerThread.MAIN).playToClient(TYPE, CODEC, SwarmPayload::handle);
    }

    public static void setClientHandler(IPayloadHandler<SwarmPayload> handler) {
        clientHandler = Objects.requireNonNull(handler);
    }

    private static void handle(SwarmPayload payload, IPayloadContext context) { clientHandler.handle(payload, context); }

    @Override public Type<SwarmPayload> type() { return TYPE; }

    private void write(ByteBuf buf) {
        int modeId = switch (mode) { case OFF -> 0; case RELEASE -> 1; case DEBUG -> 2; };
        buf.writeLong(sequence).writeByte(modeId);
        if (mode == Mode.OFF) return;

        var dots = frame.dots();
        if (!validDimension(frame.dimension(), dots.size())) throw new EncoderException("Invalid swarm dimension");
        Utf8String.write(buf, frame.dimension(), DIMENSION_LIMIT);
        writeRange(buf, dots.size(), 0, WaveRules.MAX_WAVES);
        var release = mode == Mode.RELEASE ? new HashSet<Point>() : null;
        for (Dot dot : dots) {
            if (mode == Mode.RELEASE) {
                // No Debug accessor or exact position bytes on this branch, even for a tainted Dot.
                if (!release.add(dot.center())) throw new EncoderException("Duplicate swarm chunk center");
                buf.writeInt(chunk(dot.center().x())).writeInt(chunk(dot.center().z()));
            } else {
                writePoint(buf, dot.center());
                writeDebug(buf, dot.debug());
            }
        }
    }

    private static SwarmPayload read(ByteBuf buf) {
        long sequence = buf.readLong();
        if (sequence <= 0) throw new DecoderException("Invalid swarm sequence");
        Mode mode = switch (buf.readUnsignedByte()) {
            case 0 -> Mode.OFF;
            case 1 -> Mode.RELEASE;
            case 2 -> Mode.DEBUG;
            default -> throw new DecoderException("Unknown swarm mode");
        };
        Frame frame = SwarmMapSnapshot.EMPTY;
        if (mode != Mode.OFF) {
            String dimension = Utf8String.read(buf, DIMENSION_LIMIT);
            int count = readRange(buf, 0, WaveRules.MAX_WAVES);
            if (!validDimension(dimension, count)) throw new DecoderException("Invalid swarm dimension");
            var dots = new ArrayList<Dot>(count);
            var release = mode == Mode.RELEASE ? new HashSet<Point>() : null;
            for (int i = 0; i < count; i++) {
                if (mode == Mode.RELEASE) {
                    var center = new Point(buf.readInt() * 16.0 + 8, buf.readInt() * 16.0 + 8);
                    if (!release.add(center)) throw new DecoderException("Duplicate swarm chunk center");
                    dots.add(new Dot(center, null));
                } else {
                    dots.add(new Dot(readPoint(buf), readDebug(buf)));
                }
            }
            frame = new Frame(dimension, dots);
        }
        if (buf.isReadable()) throw new DecoderException("Trailing swarm payload bytes");
        return new SwarmPayload(sequence, mode, frame);
    }

    private static int chunk(double center) {
        double chunk = (center - 8) / 16;
        if (chunk < Integer.MIN_VALUE || chunk > Integer.MAX_VALUE || (int) chunk * 16.0 + 8 != center)
            throw new EncoderException("Not a swarm chunk center");
        return (int) chunk;
    }

    private static boolean validDimension(String id, int dots) {
        if (id.isEmpty()) return dots == 0;
        var location = ResourceLocation.tryParse(id);
        return location != null && id.equals(location.toString());
    }

    private static void writeDebug(ByteBuf buf, Debug debug) {
        if (debug == null) throw new EncoderException("Missing swarm debug record");
        writeRange(buf, debug.wave(), 1, WaveRules.MAX_WAVES);
        writeRange(buf, debug.dead(), 0, WaveRules.MAX_SIZE);
        writeRange(buf, debug.lost(), 0, WaveRules.MAX_SIZE);
        Utf8String.write(buf, debug.state(), STATE_LIMIT);
        writeRange(buf, debug.members().size(), 0, WaveRules.MAX_SIZE);
        for (Member member : debug.members()) {
            writeRange(buf, member.number(), 1, WaveRules.MAX_SIZE);
            buf.writeByte((member.leader() ? 1 : 0) | (member.lagging() ? 2 : 0));
            writePoint(buf, member.position());
        }
        writeOptionalPoint(buf, debug.direction());
        writeRange(buf, debug.trail().size(), 0, SwarmMapSnapshot.TRAIL_LIMIT);
        for (Point point : debug.trail()) writePoint(buf, point);
        writeOptionalPoint(buf, debug.breach());
    }

    private static Debug readDebug(ByteBuf buf) {
        int wave = readRange(buf, 1, WaveRules.MAX_WAVES);
        int dead = readRange(buf, 0, WaveRules.MAX_SIZE);
        int lost = readRange(buf, 0, WaveRules.MAX_SIZE);
        String state = Utf8String.read(buf, STATE_LIMIT);
        int count = readRange(buf, 0, WaveRules.MAX_SIZE);
        var members = new ArrayList<Member>(count);
        for (int i = 0; i < count; i++) {
            int member = readRange(buf, 1, WaveRules.MAX_SIZE);
            int flags = readRange(buf, 0, 3);
            members.add(new Member(member, readPoint(buf), (flags & 1) != 0, (flags & 2) != 0));
        }
        Point direction = readOptionalPoint(buf);
        int steps = readRange(buf, 0, SwarmMapSnapshot.TRAIL_LIMIT);
        var trail = new ArrayList<Point>(steps);
        for (int i = 0; i < steps; i++) trail.add(readPoint(buf));
        return new Debug(wave, members, dead, lost, state, direction, trail, readOptionalPoint(buf));
    }

    private static void writeRange(ByteBuf buf, int value, int min, int max) {
        if (value < min || value > max) throw new EncoderException("Swarm value outside [" + min + ", " + max + "]");
        buf.writeByte(value);
    }

    private static int readRange(ByteBuf buf, int min, int max) {
        int value = buf.readUnsignedByte();
        if (value < min || value > max) throw new DecoderException("Swarm value outside [" + min + ", " + max + "]");
        return value;
    }

    private static void writePoint(ByteBuf buf, Point point) {
        if (!finite(point.x(), point.z())) throw new EncoderException("Non-finite swarm point");
        buf.writeDouble(point.x()).writeDouble(point.z());
    }

    private static Point readPoint(ByteBuf buf) {
        double x = buf.readDouble(), z = buf.readDouble();
        if (!finite(x, z)) throw new DecoderException("Non-finite swarm point");
        return new Point(x, z);
    }

    private static boolean finite(double x, double z) { return Double.isFinite(x) && Double.isFinite(z); }

    private static void writeOptionalPoint(ByteBuf buf, Point point) {
        buf.writeBoolean(point != null);
        if (point != null) writePoint(buf, point);
    }

    private static Point readOptionalPoint(ByteBuf buf) {
        return readRange(buf, 0, 1) == 1 ? readPoint(buf) : null;
    }
}
