package su.tactics.retrogen;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;

/** One checksummed monotonic snapshot per reviewed chunk inside one dimension's private directory. Files are world-private
 * administration state, not datapack or client resources. No preview-time file creation. */
final class GuardLedger {
    private static final int LIMIT = 4 * 1024 * 1024;
    private GuardLedger() {}

    static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static void directory(Path dir) throws IOException {
        if (!Files.readAttributes(dir, BasicFileAttributes.class, NOFOLLOW_LINKS).isDirectory())
            throw new IOException("Expected a real world-local directory: " + dir);
    }

    static byte[] read(Path dir, String name) throws IOException {
        directory(dir);
        Path file = dir.resolve(name);
        if (!Files.readAttributes(file, BasicFileAttributes.class, NOFOLLOW_LINKS).isRegularFile())
            throw new IOException("Expected regular file: " + file);
        try (FileChannel input = FileChannel.open(file, READ, NOFOLLOW_LINKS)) {
            long n = input.size();
            if (n > LIMIT) throw new IOException("Oversized " + file);
            ByteBuffer buffer = ByteBuffer.allocate((int)n);
            while (buffer.hasRemaining()) if (input.read(buffer) < 0) throw new IOException("Truncated " + file);
            if (input.read(ByteBuffer.allocate(1)) != -1) throw new IOException("Changed size while reading " + file);
            return buffer.array();
        }
    }

    // Stable path even on upgrade. An older binary must refuse v2, not overlook a second
    // ledger file and treat all its reservations as pending.
    private static String name(ChunkPos chunk) { return "ledger." + chunk.x + "." + chunk.z + ".v1"; }
    private static String header(ChunkPos chunk, int version) {
        return "tsuretrogen/v" + version + " minecraft:overworld " + chunk.x + "," + chunk.z + "\n";
    }
    private static final Set<String> STORED = Set.of("reserved", "applied", "skipped_existing", "empty");

    static Set<ResourceLocation> entries(Path dir, ChunkPos chunk) throws IOException {
        return states(dir, chunk).keySet();
    }

    static Map<ResourceLocation, String> states(Path dir, ChunkPos chunk) throws IOException {
        byte[] data;
        try {
            data = read(dir, name(chunk));
        } catch (NoSuchFileException absent) {
            directory(dir); // a missing/unreadable parent is not an empty ledger
            return Map.of();
        }
        String record = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
        int sep = record.indexOf('\n');
        if (sep != 64) throw new IOException("Malformed ledger for " + chunk);
        String body = record.substring(sep + 1);
        boolean legacy = body.startsWith(header(chunk, 1));
        String prefix = header(chunk, legacy ? 1 : 2);
        if (!hash(body.getBytes(StandardCharsets.UTF_8)).equals(record.substring(0, sep))
                || !body.startsWith(prefix) || !body.endsWith("\n") || body.length() <= prefix.length() + 1)
            throw new IOException("Invalid ledger checksum, coordinates or contents for " + chunk);
        Map<ResourceLocation, String> found = new TreeMap<>();
        for (String entry : body.substring(prefix.length(), body.length() - 1).split("\n", -1)) {
            String state = "reserved", rule = entry;
            if (!legacy) {
                int space = entry.indexOf(' ');
                if (space < 1) throw new IOException("Missing ledger state for " + chunk);
                state = entry.substring(0, space);
                if (!STORED.contains(state)) throw new IOException("Invalid ledger state for " + chunk);
                rule = entry.substring(space + 1);
            }
            try {
                if (found.put(Guard.ruleId(rule), state) != null) throw new IOException("Duplicate ledger entry for " + chunk);
            } catch (IllegalArgumentException e) {
                throw new IOException("Invalid ledger entry for " + chunk, e);
            }
        }
        return found;
    }

    // Minecraft already holds the world's exclusive session.lock. Serialize all Guard instances
    // in this JVM as well, and always merge from disk, not from a stale preview snapshot.
    static void reserve(Path dir, ChunkPos chunk, Collection<ResourceLocation> rules) throws IOException {
        Map<ResourceLocation, String> requested = new TreeMap<>();
        for (var rule : rules) if (requested.put(rule, "reserved") != null) throw new IOException("Duplicate rule: " + rule);
        record(dir, chunk, requested, false, () -> {});
    }

    @FunctionalInterface interface BeforeCommit { void check() throws IOException; }

    static synchronized void record(Path dir, ChunkPos chunk, Map<ResourceLocation,String> requested,
                                    boolean forceExisting, BeforeCommit beforeCommit) throws IOException {
        if (requested.isEmpty()) throw new IOException("Empty batch for " + chunk);
        Map<ResourceLocation, String> next = new TreeMap<>(states(dir, chunk));
        for (var e : requested.entrySet()) {
            String from = next.getOrDefault(e.getKey(), "pending"), to = e.getValue();
            boolean valid = switch (from) {
                case "pending" -> "skipped_existing".equals(to) || "reserved".equals(to) || "empty".equals(to);
                case "skipped_existing" -> forceExisting && ("reserved".equals(to) || "empty".equals(to));
                case "reserved" -> "applied".equals(to);
                default -> false;
            };
            if (!valid) throw new IOException("Refused transition " + from + " -> " + to + " for " + chunk + " / " + e.getKey());
            next.put(e.getKey(), to);
        }
        StringBuilder body = new StringBuilder(header(chunk, 2));
        next.forEach((rule, state) -> body.append(state).append(' ').append(rule).append('\n'));
        String content = body.toString();
        byte[] record = (hash(content.getBytes(StandardCharsets.UTF_8)) + "\n" + content).getBytes(StandardCharsets.UTF_8);
        if (record.length > LIMIT) throw new IOException("Ledger exceeds size limit for " + chunk);

        Path tmp = Files.createTempFile(dir, ".reservation-", ".tmp");
        try {
            try (FileChannel output = FileChannel.open(tmp, WRITE, NOFOLLOW_LINKS)) {
                ByteBuffer buffer = ByteBuffer.wrap(record);
                while (buffer.hasRemaining()) output.write(buffer);
                output.force(true);
            }
            beforeCommit.check(); // fail closed on stale policy immediately before publishing
            Files.move(tmp, dir.resolve(name(chunk)), ATOMIC_MOVE, REPLACE_EXISTING);
            // On filesystems lacking atomic replacement or durable directories, refuse to apply.
            syncDirectory(dir);
            syncDirectory(dir.getParent()); // also persist the operator-created tsuretrogen directory entry
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static void syncDirectory(Path dir) throws IOException {
        try (FileChannel directory = FileChannel.open(dir, READ, NOFOLLOW_LINKS)) { directory.force(true); }
    }
}
