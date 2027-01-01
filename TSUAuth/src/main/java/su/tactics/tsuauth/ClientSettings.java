package su.tactics.tsuauth;

import java.io.IOException;
import java.net.IDN;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Profile-local settings. Nothing here is supplied by the authentication challenge. */
public final class ClientSettings {
    public static final int MAX_ALIAS_CHARS = 16_384;
    public static final String FILE = ".tsuauth/client-settings-v1.txt";
    public static final String REALMS_FILE = "config/tsuauth-realms.properties";
    private final Map<String, String> realms;
    private final boolean perServer;
    private final Map<String, String> aliases;

    private final boolean checkHost;
    public boolean checkHost() { return checkHost; }
    public ClientSettings withHostCheck(boolean enabled) { return new ClientSettings(perServer, aliases, realms, enabled); }
    private ClientSettings(boolean perServer, Map<String, String> aliases, Map<String, String> realms, boolean checkHost) {
        this.checkHost = checkHost;
        this.realms = realms;
        this.perServer = perServer;
        this.aliases = aliases;
    }

    public static ClientSettings defaults() { return new ClientSettings(false, Map.of(), Map.of(), true); }
    public boolean perServer() { return perServer; }
    public ClientSettings withPerServer(boolean value) { return new ClientSettings(value, aliases, realms, checkHost); }

    /** Canonical, explicit host:port without DNS/SRV lookup. Keep v1 host spellings for key lookup. */
    static String endpoint(String input) {
        String address = input.strip();
        if (address.isEmpty() || address.length() > 512) throw new IllegalArgumentException();
        String host = address, port = null;
        if (address.startsWith("[")) {
            int end = address.indexOf(']');
            if (end < 0) throw new IllegalArgumentException();
            host = address.substring(1, end);
            if (!host.contains(":")) throw new IllegalArgumentException();
            if (end + 1 < address.length()) {
                if (address.charAt(end + 1) != ':') throw new IllegalArgumentException();
                port = address.substring(end + 2);
            }
        } else if (address.indexOf(':') >= 0 && address.indexOf(':') == address.lastIndexOf(':')) {
            int split = address.indexOf(':');
            host = address.substring(0, split);
            port = address.substring(split + 1);
        }
        int number = 25565;
        if (port != null) {
            if (!port.matches("[0-9]{1,5}")) throw new IllegalArgumentException();
            number = Integer.parseInt(port);
            if (number < 1 || number > 65535) throw new IllegalArgumentException();
        }
        if (host.contains(":")) {
            // URI validates the literal's syntax without opening a socket or consulting DNS.
            if (!host.matches("[A-Fa-f0-9:.]+(?:%[A-Za-z0-9_.]+)?")) throw new IllegalArgumentException();
            host = URI.create("http://[" + host + "]").getHost().toLowerCase(Locale.ROOT);
        } else {
            host = IDN.toASCII(host).toLowerCase(Locale.ROOT);
            if (host.length() > 254 || !host.matches("[a-z0-9_-]+(?:\\.[a-z0-9_-]+)*\\.?"))
                throw new IllegalArgumentException();
        }
        return host + ":" + number;
    }

    // Strict properties subset: group = namespace:label address [address ...].
    // Reject duplicate keys rather than silently accepting Properties' last value.
    private static Map<String, String> loadRealms(Path profile) throws IOException {
        byte[] bytes;
        try (var input = Files.newInputStream(profile.resolve(REALMS_FILE))) {
            bytes = input.readNBytes(65537);
            if (bytes.length > 65536) throw new IOException("realm configuration too large");
        } catch (NoSuchFileException missing) { return Map.of(); }
        String text = StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        var groups = new java.util.HashSet<String>();
        var result = new TreeMap<String, String>();
        for (String line : text.lines().toList()) {
            line = line.strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] pair = line.split("=", -1);
            if (pair.length != 2 || !pair[0].strip().matches("[a-z0-9_-]{1,64}") || !groups.add(pair[0].strip()))
                throw new IOException("invalid or duplicate realm group");
            String[] fields = pair[1].strip().split("[ \\t]+");
            // Cannot collide with an ordinary endpoint, whose last component is a numeric port.
            if (fields.length < 2 || !fields[0].matches("[a-z0-9_-]{1,64}:[a-z][a-z0-9_-]{0,63}"))
                throw new IOException("invalid realm or missing address");
            for (int i = 1; i < fields.length; i++) {
                String address;
                try { address = endpoint(fields[i]); }
                catch (IllegalArgumentException ex) { throw new IOException("invalid realm address", ex); }
                if (result.putIfAbsent(address, fields[0]) != null)
                    throw new IOException("duplicate realm address");
            }
        }
        if (result.isEmpty()) throw new IOException("empty realm configuration");
        return Map.copyOf(result);
    }

    /** Address before user aliases, including any historical mapping in both key modes. */
    public String actualRealmFor(String serverAddress) {
        return realm(endpoint(serverAddress));
    }

    private String realm(String primary) {
        String configured = realms.get(primary);
        if (configured != null) return configured;
        return primary.replace("[", "").replace("]", ""); // v1 used unbracketed getHost() for IPv6
    }

    public String realmFor(String serverAddress) {
        String primary = endpoint(serverAddress);
        if (perServer) primary = aliases.getOrDefault(primary, primary);
        return realm(primary);
    }

    public String aliasText() {
        StringBuilder out = new StringBuilder();
        aliases.forEach((from, to) -> out.append(from).append(" = ").append(to).append('\n'));
        return out.toString();
    }

    /** One explicitly chosen alternate = primary address per line. No chains, cycles or overrides of v1. */
    public ClientSettings withAliases(String text) {
        if (text.length() > MAX_ALIAS_CHARS) throw new IllegalArgumentException();
        TreeMap<String, String> result = new TreeMap<>();
        for (String line : text.lines().toList()) {
            if (line.isBlank()) continue;
            String[] pair = line.split("=", -1);
            if (pair.length != 2) throw new IllegalArgumentException();
            String from = endpoint(pair[0]), to = endpoint(pair[1]);
            if (realms.containsKey(from) || result.putIfAbsent(from, to) != null) throw new IllegalArgumentException();
        }
        for (String to : result.values()) if (result.containsKey(to)) throw new IllegalArgumentException();
        ClientSettings settings = new ClientSettings(perServer, Collections.unmodifiableMap(result), realms, checkHost);
        if (settings.aliasText().length() > MAX_ALIAS_CHARS) throw new IllegalArgumentException();
        return settings;
    }

    public static ClientSettings load(Path profile) throws IOException {
        return loadSettings(profile, loadRealms(profile));
    }

    static boolean hostCheckEnabled(Path profile) throws IOException {
        return loadSettings(profile, Map.of()).checkHost();
    }

    private static ClientSettings loadSettings(Path profile, Map<String,String> realms) throws IOException {
        var base = new ClientSettings(false, Map.of(), realms, true);
        Path path = profile.resolve(FILE);
        String text;
        try (var input = Files.newInputStream(path)) {
            // A saved file is normalized ASCII. Bound external edits before allocating/parsing.
            byte[] bytes = input.readNBytes(4 * MAX_ALIAS_CHARS + 64);
            if (bytes.length == 4 * MAX_ALIAS_CHARS + 64) throw new IOException("settings too large");
            text = new String(bytes, StandardCharsets.UTF_8);
        } catch (NoSuchFileException missing) { return base; }
        if (text.startsWith("host-check-off\n")) {
            base = base.withHostCheck(false);
            text = text.substring("host-check-off\n".length());
        }
        int end = text.indexOf('\n');
        if (end < 0) throw new IOException("invalid settings header");
        boolean perServer = switch (text.substring(0, end).stripTrailing()) {
            case "one-key-for-all-servers" -> false;
            case "one-key-per-server" -> true;
            default -> throw new IOException("invalid settings scope");
        };
        try { return base.withPerServer(perServer).withAliases(text.substring(end + 1)); }
        catch (IllegalArgumentException ex) { throw new IOException("invalid settings aliases", ex); }
    }

    public void save(Path profile) throws IOException {
        Path path = profile.resolve(FILE);
        Files.createDirectories(path.getParent());
        String text = (checkHost ? "" : "host-check-off\n") + (perServer ? "one-key-per-server\n" : "one-key-for-all-servers\n") + aliasText();
        FilesSafe.put(path, text.getBytes(StandardCharsets.UTF_8));
    }
}
