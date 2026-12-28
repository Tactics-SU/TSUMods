package su.tactics.tsubiters.waves;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.connection.ConnectionType;
import static su.tactics.tsubiters.waves.SwarmMap.*;
import static su.tactics.tsubiters.waves.SwarmMap.Mode.*;

/** Runs on the named dedicated-server classpath; no Minecraft bootstrap, map mod, or sockets. */
public final class SwarmNetworkOffline {
    private static final String WORLD = "minecraft:overworld", OTHER = "minecraft:the_nether";
    private static final Point PRECISE = new Point(-0.25, 16.125), CENTER = new Point(-8, 24);
    private static final Debug DETAIL = new Debug(1, List.of(new Member(2, PRECISE, true, true)), 3, 1, "Поход",
            new Point(1, 0), List.of(new Point(-1.25, 16.125), PRECISE), new Point(11.5, 2.5));
    private static final Frame DEBUG_FRAME = new Frame(WORLD, List.of(new Dot(PRECISE, DETAIL)));
    private static final Frame RELEASE_FRAME = new Frame(WORLD, List.of(new Dot(CENTER, null)));
    private static final Frame EMPTY = new Frame("", List.of());

    public static void main(String[] args) {
        wire();
        limits();
        delivery();
        histories();
        System.out.println("SwarmNetworkOffline PASS: real play payload codec, wire schema and limits, privilege and world filters, lifecycle, history isolation");
    }

    private static void wire() {
        long sequence = 0x0102030405060708L;
        Frame projected = SwarmMapSnapshot.release(WORLD, List.of(PRECISE, new Point(-16, 31.25), new Point(16, -16.01)));
        var release = new SwarmPayload(sequence, RELEASE, projected);
        var tainted = new SwarmPayload(sequence, RELEASE,
                new Frame(WORLD, projected.dots().stream().map(dot -> new Dot(dot.center(), DETAIL)).toList()));
        byte[] expected = bytes(prefix(sequence, 1, WORLD, 2).putInt(-1).putInt(1).putInt(1).putInt(-2));
        check(Arrays.equals(encode(release), expected), "RELEASE must be only header, dimension, ordered distinct signed chunk pairs");
        check(Arrays.equals(encode(tainted), expected), "DEBUG fields changed RELEASE wire bytes");
        check(decode(expected).equals(release), "RELEASE decoded frame");
        check(release.type().equals(SwarmPayload.TYPE), "payload type");
        wrappedPayload(release, expected);
        check(projected.dots().get(0).center().equals(CENTER)
                && projected.dots().get(1).center().equals(new Point(24, -24)), "negative floor and positive chunk boundary");

        var debug = new SwarmPayload(sequence + 1, DEBUG, DEBUG_FRAME);
        var full = prefix(sequence + 1, 2, WORLD, 1).putDouble(-0.25).putDouble(16.125);
        full.put(new byte[]{1, 3, 1});
        utf(full, "Поход");
        full.put(new byte[]{1, 2, 3}).putDouble(-0.25).putDouble(16.125);
        full.put((byte) 1).putDouble(1).putDouble(0);
        full.put((byte) 2).putDouble(-1.25).putDouble(16.125).putDouble(-0.25).putDouble(16.125);
        full.put((byte) 1).putDouble(11.5).putDouble(2.5);
        check(Arrays.equals(encode(debug), bytes(full)) && decode(bytes(full)).equals(debug), "DEBUG field schema and precision");
        var sparse = new SwarmPayload(sequence + 2, DEBUG, new Frame(OTHER,
                List.of(new Dot(PRECISE, new Debug(1, List.of(), 0, 0, "Ожидание", null, List.of(), null)))));
        check(decode(encode(sparse)).equals(sparse), "nullable DEBUG fields");

        byte[] off = bytes(ByteBuffer.allocate(9).putLong(sequence + 3).put((byte) 0));
        check(Arrays.equals(encode(new SwarmPayload(sequence + 3, OFF, EMPTY)), off)
                && decode(off).equals(new SwarmPayload(sequence + 3, OFF, EMPTY)), "OFF contains no dimension or dots");
        for (Mode mode : List.of(RELEASE, DEBUG)) {
            var clear = new SwarmPayload(sequence + 4, mode, EMPTY);
            check(encode(clear).length == 11 && decode(encode(clear)).equals(clear), "empty " + mode + " clears the layer");
        }
    }

    private static void wrappedPayload(SwarmPayload payload, byte[] raw) {
        var entry = new CustomPacketPayload.TypeAndCodec<RegistryFriendlyByteBuf, SwarmPayload>(SwarmPayload.TYPE, SwarmPayload.CODEC.cast());
        var wrapper = CustomPacketPayload.<RegistryFriendlyByteBuf>codec(id -> { throw new AssertionError(id); },
                List.of(entry), ConnectionProtocol.PLAY, PacketFlow.CLIENTBOUND);
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE);
        try {
            wrapper.encode(buf, payload);
                byte[] expected = bytes(utf(ByteBuffer.allocate(raw.length + 32), "tsubiters:swarm_map").put(raw));
            check(Arrays.equals(ByteBufUtil.getBytes(buf), expected), "Minecraft custom payload framing and registered type ID");
            check(wrapper.decode(buf).equals(payload), "Minecraft wrapper decoded the exact " + payload.mode() + " frame");
        } finally { buf.release(); }
    }

    private static void limits() {
        byte[] good = encode(new SwarmPayload(1, DEBUG, DEBUG_FRAME));
        for (int length = 0; length < good.length; length++) rejected(Arrays.copyOf(good, length), "truncated DEBUG");
        rejected(Arrays.copyOf(good, good.length + 1), "extra bytes on DEBUG");
        rejected(bytes(ByteBuffer.allocate(10).putLong(1).put((byte) 0).put((byte) 42)), "extra bytes on OFF");
        rejected(bytes(ByteBuffer.allocate(9).putLong(1).put((byte) 255)), "unknown mode");
        rejected(bytes(ByteBuffer.allocate(9).putLong(0).put((byte) 0)), "zero sequence");
        rejected(bytes(ByteBuffer.allocate(9).putLong(-1).put((byte) 0)), "negative sequence");
        rejected(bytes(prefix(1, 1, WORLD, 9)), "oversized dot count");
        rejected(bytes(prefix(1, 1, "", 1)), "nonempty frame without dimension");
        rejected(bytes(prefix(1, 1, "wrong dimension", 0)), "invalid dimension");
        rejected(bytes(prefix(1, 1, "tsu:" + "x".repeat(253), 0)), "oversized dimension");
        rejected(bytes(prefix(1, 1, WORLD, 2).putLong(0).putLong(0)), "duplicate RELEASE chunk pair");
        rejected(bytes(prefix(1, 2, WORLD, 1).putDouble(Double.NaN).putDouble(0)), "nonfinite point");
        rejected(bytes(debugStart().put((byte) 201)), "oversized member count");
        rejected(bytes(debugStart().put(new byte[]{1, (byte) 201, 0}).putDouble(0).putDouble(0)), "oversized member slot");
        rejected(bytes(debugHead().put(new byte[]{1, (byte) 201, 0})), "oversized dead count");
        rejected(bytes(debugHead().put(new byte[]{1, 0, (byte) 201})), "oversized lost count");
        rejected(bytes(debugStart().put((byte) 1).put((byte) 1).put((byte) 4)), "undefined member flags");
        rejected(bytes(debugStart().put(new byte[]{0, 2})), "invalid optional-point flag");
        rejected(bytes(debugStart().put(new byte[]{0, 0, 33})), "oversized trail");

        List<Member> members = new ArrayList<>();
        for (int i = 1; i <= 200; i++) members.add(new Member(i, PRECISE, i == 1, i == 200));
        var max = new Debug(8, members, 0, 0, "界".repeat(32), PRECISE, Collections.nCopies(32, PRECISE), PRECISE);
        var single = new SwarmPayload(Long.MAX_VALUE, DEBUG, new Frame(WORLD, List.of(new Dot(PRECISE, max))));
        byte[] raw = encode(single);
        check(decode(raw).equals(single), "200 members, including slots 128 and 200, and all 32 trail points");
        wrappedPayload(single, raw);
        // Syntactic codec bounds, not a combination that the wave scheduler can produce.
        var largest = new SwarmPayload(Long.MAX_VALUE, DEBUG,
                new Frame("tsu:" + "x".repeat(252), Collections.nCopies(8, new Dot(PRECISE, max))));
        byte[] largestRaw = encode(largest);
        check(largestRaw.length == 9 + 2 + 256 + 1 + 8 * (16 + 3 + 1 + 96 + 1 + 200 * 18 + 17 + 1 + 32 * 16 + 17),
                "bounded payload size and unchanged byte layout");
        check(decode(largestRaw).equals(largest), "all codec bounds are inclusive");
        wrappedPayload(largest, largestRaw);
        for (var terminal : List.of(new Debug(1, List.of(), 200, 0, "DEAD", null, List.of(), null),
                                    new Debug(2, List.of(), 0, 200, "LOST", null, List.of(), null))) {
            var payload = new SwarmPayload(1, DEBUG, new Frame(WORLD, List.of(new Dot(PRECISE, terminal))));
            check(decode(encode(payload)).equals(payload), "unsigned terminal counts at 200");
        }
        members.add(new Member(201, PRECISE, false, false));
        cannotEncode(new SwarmPayload(1, DEBUG, new Frame(WORLD, List.of(new Dot(PRECISE,
                new Debug(1, members, 0, 0, "Поход", null, List.of(), null))))), "201 members");
        cannotEncode(new SwarmPayload(1, DEBUG, new Frame(WORLD, List.of(new Dot(PRECISE,
                new Debug(1, List.of(members.getLast()), 0, 0, "Поход", null, List.of(), null))))), "slot 201");
        var badCenter = new Frame(WORLD, List.of(new Dot(new Point(Math.nextDown(-8.0), 24), null)));
        cannotEncode(new SwarmPayload(1, RELEASE, badCenter), "exact point rather than a RELEASE chunk center");
    }

    private static void delivery() {
        for (int level = 0; level <= 4; level++) {
            check(SwarmNetwork.allowedMode(OFF, level, true) == OFF, "configured OFF");
            check(SwarmNetwork.allowedMode(RELEASE, level, true) == RELEASE, "no DEBUG in configured RELEASE");
            check(SwarmNetwork.allowedMode(DEBUG, level, false) == RELEASE, "denied command permission");
            check(SwarmNetwork.allowedMode(DEBUG, level, true) == (level >= 2 ? DEBUG : RELEASE),
                    "explicit OP membership and level required even for an integrated owner with commands");
        }

        var net = new SwarmNetwork();
        var source = new Object();
        // Equal contents model two connections for the same profile: equality is not a connection key.
        Object regular = new String("profile"), op = new String("profile"), elsewhere = new Object();
        var reads = new EnumMap<Mode, Integer>(Mode.class);
        var frames = frames(source, reads);
        long seq = verify(net.next(regular, WORLD, RELEASE, 0, 20, frames), RELEASE, RELEASE_FRAME, 0);
        seq = verify(net.next(op, WORLD, DEBUG, 0, 20, frames), DEBUG, DEBUG_FRAME, seq);
        seq = verify(net.next(elsewhere, OTHER, DEBUG, 0, 20, frames), DEBUG, EMPTY, seq);
        seq = verify(net.next(new Object(), WORLD, DEBUG, 0, 20, frames), DEBUG, DEBUG_FRAME, seq);
        check(reads.equals(Map.of(RELEASE, 1, DEBUG, 1)), "one producer read per effective mode per tick; no other-world read");

        seq = verify(net.next(op, WORLD, SwarmNetwork.allowedMode(DEBUG, 0, true), 1, 20, frames(source, reads)), RELEASE, RELEASE_FRAME, seq);
        seq = verify(net.next(regular, WORLD, OFF, 2, 20, frames(source, reads)), OFF, EMPTY, seq);
        var third = frames(source, reads);
        check(net.next(regular, WORLD, OFF, 3, 20, third) == null, "OFF sent once, not periodically");
        seq = verify(net.next(regular, WORLD, RELEASE, 3, 20, third), RELEASE, RELEASE_FRAME, seq);
        seq = verify(net.next(regular, OTHER, RELEASE, 4, 20, frames(source, reads)), RELEASE, EMPTY, seq);
        seq = verify(net.next(regular, WORLD, RELEASE, 5, 20, frames(source, reads)), RELEASE, RELEASE_FRAME, seq);
        net.forget(regular); // same-dimension respawn
        seq = verify(net.next(regular, WORLD, RELEASE, 6, 20, frames(source, reads)), RELEASE, RELEASE_FRAME, seq);
        check(net.next(regular, WORLD, RELEASE, 25, 20, frames(source, reads)) == null, "respawn resets period, not sequence");
        seq = verify(net.next(regular, WORLD, RELEASE, 26, 20, frames(source, reads)), RELEASE, RELEASE_FRAME, seq);
        var ended = new SwarmNetwork.Frames(null, "", ignored -> { throw new AssertionError("read an ended series"); });
        seq = verify(net.next(regular, WORLD, RELEASE, 27, 20, ended), RELEASE, EMPTY, seq);
        seq = verify(net.next(regular, WORLD, RELEASE, 28, 20, frames(new Object(), reads)), RELEASE, RELEASE_FRAME, seq);
        net.forget(regular); // logout
        var reconnected = new String("profile");
        seq = verify(net.next(reconnected, WORLD, RELEASE, 29, 20, frames(source, reads)), RELEASE, RELEASE_FRAME, seq);
        var wrong = new SwarmNetwork.Frames(source, WORLD, ignored -> new Frame(OTHER, DEBUG_FRAME.dots()));
        verify(net.next(reconnected, WORLD, DEBUG, 30, 20, wrong), DEBUG, EMPTY, seq);
        verify(new SwarmNetwork().next(reconnected, WORLD, DEBUG, 0, 20, frames(source, reads)), DEBUG, DEBUG_FRAME, 0);
    }

    private static SwarmNetwork.Frames frames(Object series, EnumMap<Mode, Integer> reads) {
        return new SwarmNetwork.Frames(series, WORLD, mode -> {
            reads.merge(mode, 1, Integer::sum);
            return mode == DEBUG ? DEBUG_FRAME : RELEASE_FRAME;
        });
    }

    private static long verify(SwarmPayload payload, Mode mode, Frame frame, long prior) {
        check(payload != null && payload.sequence() == prior + 1 && payload.mode() == mode && payload.frame().equals(frame),
                "expected next server sequence in " + mode + " with " + frame + ", got " + payload);
        return payload.sequence();
    }

    private static void histories() {
        var web = new SwarmMapSnapshot();
        var xaero = new SwarmMapSnapshot();
        var series = new Object();
        for (long tick = 0; tick < 3; tick++) {
            var p = new Point(tick, 0);
            var members = List.of(new Member(1, p, true, false));
            xaero.scope(DEBUG, series, WORLD);
            xaero.observe(1, tick, members, p, true);
            web.scope(OFF, series, WORLD);
            SwarmMapSnapshot.release(WORLD, List.of(p));
        }
        check(xaero.motion(1).trail().size() == 3 && xaero.motion(1).direction().equals(new Point(1, 0)),
                "web OFF and RELEASE projection preserve Xaero DEBUG trail");
        web.scope(DEBUG, series, WORLD);
        web.observe(1, 3, DETAIL.members(), PRECISE, true);
        xaero.scope(RELEASE, series, WORLD);
        check(xaero.motion(1).trail().isEmpty() && web.motion(1).trail().equals(List.of(PRECISE)),
                "Xaero downgrade resets only Xaero DEBUG history");
    }

    private static ByteBuffer debugHead() {
        return prefix(1, 2, WORLD, 1).putDouble(-0.25).putDouble(16.125);
    }

    private static ByteBuffer debugStart() {
        return utf(debugHead().put(new byte[]{1, 0, 0}), "Поход");
    }

    private static ByteBuffer prefix(long sequence, int id, String dimension, int count) {
        return utf(ByteBuffer.allocate(1024).putLong(sequence).put((byte) id), dimension).put((byte) count);
    }

    // Independent wire fixture for Minecraft's unsigned VarInt byte length (these strings need at most two bytes).
    private static ByteBuffer utf(ByteBuffer buf, String text) {
        byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);
        if (utf8.length >= 128) buf.put((byte) (utf8.length | 128)).put((byte) (utf8.length >> 7));
        else buf.put((byte) utf8.length);
        return buf.put(utf8);
    }

    private static byte[] bytes(ByteBuffer fixture) { return Arrays.copyOf(fixture.array(), fixture.position()); }

    private static byte[] encode(SwarmPayload payload) {
        ByteBuf buf = Unpooled.buffer();
        try {
            SwarmPayload.CODEC.encode(buf, payload);
            return ByteBufUtil.getBytes(buf);
        } finally { buf.release(); }
    }

    private static SwarmPayload decode(byte[] data) {
        ByteBuf buf = Unpooled.wrappedBuffer(data);
        try { return SwarmPayload.CODEC.decode(buf); }
        finally { buf.release(); }
    }

    private static void rejected(byte[] data, String label) {
        try {
            decode(data);
            throw new AssertionError("accepted " + label);
        } catch (DecoderException | IndexOutOfBoundsException expected) { /* malformed or truncated */ }
    }

    private static void cannotEncode(SwarmPayload payload, String label) {
        try {
            encode(payload);
            throw new AssertionError("accepted " + label);
        } catch (EncoderException expected) { /* branch fails closed */ }
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
