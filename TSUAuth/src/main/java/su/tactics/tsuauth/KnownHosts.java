package su.tactics.tsuauth;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Objects;
import java.util.TreeMap;

/** One profile, independent of player key policy. The address comes from the local server entry. */
public final class KnownHosts {
    private static final String HEADER = "TSUAUTH-HOSTS-1";
    private static final int LIMIT = 4 * 1024 * 1024;
    private KnownHosts() {}
    public record Change(Path profile, String address, String previous, String offered) {}

    private static TreeMap<String,String> read(Path file) throws IOException {
        var rows = new TreeMap<String,String>();
        if (Files.notExists(file)) return rows;
        if (Files.size(file) > LIMIT) throw new IOException("host list too large");
        var lines = Files.readAllLines(file);
        if (lines.isEmpty() || !HEADER.equals(lines.getFirst())) throw new IOException("invalid host list");
        for (String line : lines.subList(1, lines.size())) {
            var fields = line.split("\t", -1);
            if (fields.length != 2 || !fields[1].matches("[0-9a-f]{64}") ||
                    !ClientSettings.endpoint(fields[0]).equals(fields[0]) || rows.put(fields[0], fields[1]) != null)
                throw new IOException("invalid host entry");
        }
        return rows;
    }

    /** Detect a missing handshake even if the peer never sends a TSUAuth cookie. */
    public static boolean requiresProof(Path profile, String address) throws IOException {
        Path file = profile.resolve(".tsuauth/known_hosts");
        if (Files.notExists(file) || !ClientSettings.hostCheckEnabled(profile)) return false;
        return read(file).containsKey(ClientSettings.endpoint(address));
    }

    public static Change check(Path profile, String address, String offered, boolean enabled) throws IOException {
        if (!enabled) return null;
        return update(new Change(profile, ClientSettings.endpoint(address), null, offered));
    }

    public static void accept(Change change) throws IOException {
        if (change.previous() == null || update(change) != null) throw new IOException("stale host change");
    }

    // Only the exact replacement displayed on screen can overwrite a pin.
    private static synchronized Change update(Change change) throws IOException {
        Path dir = change.profile().resolve(".tsuauth");
        Files.createDirectories(dir);
        Path file = dir.resolve("known_hosts");
        if (!change.offered().matches("[0-9a-f]{64}") ||
                !ClientSettings.endpoint(change.address()).equals(change.address())) throw new IOException("invalid host");
        try (var channel = FileChannel.open(dir.resolve("selection.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             var lock = channel.lock()) {
            var rows = read(file);
            String old = rows.get(change.address());
            if (change.offered().equals(old)) return null;
            if (!Objects.equals(old, change.previous()))
                return new Change(change.profile(), change.address(), old, change.offered());
            rows.put(change.address(), change.offered());
            var out = new StringBuilder(HEADER).append('\n');
            rows.forEach((address, fp) -> out.append(address).append('\t').append(fp).append('\n'));
            if (out.length() > LIMIT) throw new IOException("host list full");
            FilesSafe.put(file, out.toString().getBytes(StandardCharsets.US_ASCII));
            return null;
        }
    }
}
