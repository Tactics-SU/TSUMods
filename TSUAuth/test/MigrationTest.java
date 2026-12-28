import su.tactics.tsuauth.ClientSettings;
import su.tactics.tsuauth.LocalKeys;

import java.io.IOException;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Run: java --class-path build/tsuauth-0.2.2.jar test/MigrationTest.java */
public class MigrationTest {
    private static final String A = "a.example.invalid:25565", B = "b.example.invalid:25565";
    private static final String ALT = "alt.example.invalid:25565";

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private static boolean same(KeyPair a, KeyPair b) {
        return Arrays.equals(a.getPublic().getEncoded(), b.getPublic().getEncoded())
            && Arrays.equals(a.getPrivate().getEncoded(), b.getPrivate().getEncoded());
    }
    private static void distinct(KeyPair a, KeyPair b, String what) {
        check(!Arrays.equals(a.getPublic().getEncoded(), b.getPublic().getEncoded()), what);
    }
    private static String hash(byte[] bytes) throws GeneralSecurityException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
    private static String v1Id(String realm, String nick) throws GeneralSecurityException {
        return hash((realm + "\0" + nick).getBytes(UTF_8));
    }
    // Write actual 0.1 file bytes, independently of the 0.2 selector/serializer under test.
    private static KeyPair v1(Path profile, String realm, String nick) throws Exception {
        Path dir = Files.createDirectories(profile.resolve(".tsuauth"));
        KeyPair key = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var enc = Base64.getEncoder();
        Files.writeString(dir.resolve(v1Id(realm, nick) + ".key"),
            enc.encodeToString(key.getPublic().getEncoded()) + "\n" +
            enc.encodeToString(key.getPrivate().getEncoded()) + "\n", US_ASCII, StandardOpenOption.CREATE_NEW);
        return key;
    }
    // Mirror ClientLogin's local settings reload and separate actual/canonical realm arguments.
    private static KeyPair select(Path p, String address, String nick) throws Exception {
        var s = ClientSettings.load(p);
        return LocalKeys.get(p, s.actualRealmFor(address), s.realmFor(address), nick, s.perServer());
    }
    private static void mode(Path p, boolean perServer) throws IOException {
        ClientSettings.load(p).withPerServer(perServer).save(p);
        check(ClientSettings.load(p).perServer() == perServer, "mode did not survive reload");
    }
    private static void migration(Path p, boolean perServer, boolean oldFirst) throws Exception {
        var first = v1(p, A, "Nick");
        var second = v1(p, A, "nick"); // Different case, same realm; two preexisting identities.
        mode(p, perServer);
        var shared = oldFirst ? select(p, A, "Nick") : select(p, A, "Fresh");
        if (oldFirst) check(same(first, shared), "first login replaced old key");
        else {
            distinct(first, shared, "new login adopted an unused old key");
            distinct(second, shared, "new login adopted an unused old key");
        }
        check(same(first, select(p, A, "Nick")), "lost first v1 identity");
        check(same(second, select(p, A, "nick")), "lost second v1 identity");
        check(same(shared, select(p, A, "FreshAfter")), "late v1 lookup replaced scope key");
        var other = select(p, B, "Other");
        if (perServer) distinct(shared, other, "unrelated realm shared key");
        else check(same(shared, other), "global key not shared across realms");
        mode(p, !perServer);
        // Revisit a v2 pin BEFORE creating anything in the destination scope.
        check(same(shared, select(p, A, "FreshAfter")), "mode switch rotated v2 pin");
        var after = select(p, A, "NewModeNick");
        distinct(shared, after, "v2 pin seeded opposite scope for a fresh nick");
        check(same(first, select(p, A, "Nick")) && same(second, select(p, A, "nick")), "mode switch lost v1 pins");
        mode(p, perServer);
        check(same(after, select(p, A, "NewModeNick")), "return switch rotated opposite-mode pin");
        check(same(shared, select(p, A, "LastFresh")), "original scope not restored");
    }
    private static void aliases(Path p) throws Exception {
        var oldAlt = v1(p, ALT, "AliasNick");
        var oldPrimary = v1(p, A, "AliasNick");
        var primaryOnly = v1(p, A, "PrimaryOnly");
        String rule = ALT + " = " + A + "\n";
        var defaults = ClientSettings.load(p);
        check(!defaults.perServer() && defaults.aliasText().isEmpty(), "wrong missing-file defaults");
        defaults.withAliases("ALT.example.invalid = a.example.invalid").withPerServer(true).save(p);
        var s = ClientSettings.load(p);
        check(s.perServer() && s.aliasText().equals(rule) && s.realmFor(ALT).equals(A), "alias round trip");
        check(same(oldAlt, select(p, ALT, "AliasNick")), "canonical v1 key displaced raw v1 key");
        check(same(oldPrimary, select(p, A, "AliasNick")), "alias pin displaced primary v1 key");
        check(same(primaryOnly, select(p, ALT, "PrimaryOnly")), "ignored canonical v1 key on first alias login");
        var pinned = select(p, ALT, "BeforeEdit");
        check(same(pinned, select(p, A, "AtPrimary")), "alias did not share primary scope");
        var other = select(p, B, "AtOther");
        distinct(pinned, other, "distinct primaries shared key");
        mode(p, false);
        s = ClientSettings.load(p);
        check(s.aliasText().equals(rule) && s.realmFor(ALT).equals(ALT), "global mode lost or applied alias");
        check(same(pinned, select(p, ALT, "BeforeEdit")), "global mode rotated alias pin");
        s.withAliases(ALT + " = " + B).withPerServer(true).save(p);
        check(same(other, select(p, ALT, "AfterEdit")), "fresh nick ignored alias edit");
        check(same(pinned, select(p, ALT, "BeforeEdit")), "alias edit rotated used pin");
        ClientSettings.load(p).withAliases("").save(p);
        check(ClientSettings.load(p).realmFor(ALT).equals(ALT), "alias removal not saved");
        check(same(other, select(p, ALT, "AfterEdit")), "alias removal rotated used pin");
        var independent = select(p, ALT, "AfterRemoval");
        distinct(pinned, independent, "removed alias still shares original primary");
        distinct(other, independent, "removed alias still shares edited primary");
    }
    private static void realms(Path p, boolean perServer) throws Exception {
        String realm = "example:classic";
        var config = p.resolve(ClientSettings.REALMS_FILE);
        Files.createDirectories(config.getParent());
        String rules = "# Trusted endpoints\r\nmain = " + realm + " A.EXAMPLE.invalid " + B + "\r\n";
        Files.writeString(config, rules);
        var old = v1(p, realm, "Old");
        var raw = v1(p, ALT, "Old");
        var initial = ClientSettings.load(p); // no personal settings file yet
        check(initial.actualRealmFor(A).equals(realm) && initial.realmFor(B).equals(realm), "missing initial mapping");
        mode(p, perServer);
        ClientSettings.load(p).withAliases(ALT + " = " + B).save(p);
        var settings = ClientSettings.load(p);
        check(settings.actualRealmFor(ALT).equals(ALT), "actual address followed alias");
        check(settings.realmFor(ALT).equals(perServer ? realm : ALT), "wrong alias mapping");
        check(settings.realmFor("a.example.invalid:25566").equals("a.example.invalid:25566"), "wrong port grouped");
        check(same(old, select(p, A, "Old")) && same(old, select(p, B, "Old")), "lost shared v1 key");
        check(same(raw, select(p, ALT, "Old")), "ignored original alias key");
        // Construct a pre-upgrade v2 pin using the historical realm, not the new parser.
        var pin = LocalKeys.get(p, realm, realm, "Pinned", perServer);
        var before = snapshot(p.resolve(".tsuauth"));
        check(same(pin, select(p, B, "Pinned")), "lost old v2 reference");
        check(before.equals(snapshot(p.resolve(".tsuauth"))), "rewrote existing choices");
        mode(p, !perServer);
        check(same(pin, select(p, A, "Pinned")), "mode change lost old v2 reference");
        check(same(old, select(p, B, "Old")), "mode change lost old key");
        distinct(pin, select(p, B, "NewMode"), "pin seeded opposite scope");
        check(Files.readString(config).equals(rules), "GUI save changed deployment file");
        try { settings.withAliases(A + " = " + ALT); throw new AssertionError("realm override accepted"); }
        catch (IllegalArgumentException expected) { }
    }

    private static void invalidRealms(Path p) throws Exception {
        var config = p.resolve(ClientSettings.REALMS_FILE);
        Files.createDirectories(config.getParent());
        select(p, A, "Good");
        String rule = "main = example:classic " + A + "\n";
        for (String bad : List.of("", "# empty", "main = example:classic", "main = example:25565 " + A,
                "main = example:classic bad:0", rule + "main = example:new " + B,
                rule + "other = example:new A.example.invalid", rule + "#".repeat(65536))) {
            Files.writeString(config, bad);
            refused(p, "Fresh", "malformed realm config");
        }
        Files.write(config, new byte[]{(byte)0xff});
        refused(p, "Fresh", "invalid UTF-8");
        Files.delete(config);
        ClientSettings.load(p).withAliases(A + " = " + B).save(p);
        Files.writeString(config, rule);
        refused(p, "Fresh", "conflicting saved alias");
    }

    private static Map<String,String> snapshot(Path dir) throws Exception {
        Map<String,String> state = new TreeMap<>();
        try (var paths = Files.list(dir)) {
            for (Path f : paths.toList()) state.put(f.getFileName().toString(), hash(Files.readAllBytes(f)));
        }
        return state;
    }
    private static void refused(Path p, String nick, String what) throws Exception {
        var dir = p.resolve(".tsuauth");
        var before = snapshot(dir);
        try { select(p, A, nick); throw new AssertionError("accepted " + what); }
        catch (IOException expected) { /* No fallback or silent repair. */ }
        check(before.equals(snapshot(dir)), "mutated files after " + what);
    }
    private static void corruption(Path p) throws Exception {
        v1(p, A, "Old");
        select(p, A, "Good"); // A valid fallback exists; also creates the transaction lock.
        Path dir = p.resolve(".tsuauth"), old = dir.resolve(v1Id(A, "Old") + ".key");
        Files.writeString(old, "truncated\n");
        refused(p, "Old", "truncated v1 key");
        Path pin = dir.resolve(v1Id(A, "Good") + ".use");
        String id = Files.readString(pin);
        Files.writeString(pin, "not-an-id");
        refused(p, "Good", "malformed use pin");
        Files.writeString(pin, id);
        Path scope = dir.resolve("profile.ref");
        Files.writeString(scope, "?".repeat(64));
        refused(p, "Fresh", "malformed scope ref");
        Files.writeString(scope, id);
        Path key = dir.resolve(id + ".key");
        Files.writeString(key, "truncated\n");
        refused(p, "Good", "truncated referenced key");
        Files.delete(key);
        refused(p, "Fresh", "missing scope key");
        refused(p, "Good", "missing pinned key");
        // Test load directly so a broken key cannot mask a settings failure.
        for (String bad : List.of("bad-mode\n", "one-key-per-server\nbad alias\n")) {
            Path settings = p.resolve(ClientSettings.FILE);
            Files.writeString(settings, bad);
            try { ClientSettings.load(p); throw new AssertionError("accepted malformed settings"); }
            catch (IOException expected) { check(Files.readString(settings).equals(bad), "rewrote bad settings"); }
        }
    }
    // The first return visit in the new mode can also be the original v1 owner, not a later v2 pin.
    private static void oldPinFirstAfterSwitch(Path p, boolean perServer) throws Exception {
        var old = v1(p, A, "Old");
        mode(p, perServer);
        check(same(old, select(p, A, "Old")) && same(old, select(p, A, "Before")), "v1 did not seed first scope");
        mode(p, !perServer);
        check(same(old, select(p, A, "Old")), "v1 pin changed on switch");
        distinct(old, select(p, A, "After"), "fresh nick reused the first scope's key after revisiting the v1 owner");
    }
    @FunctionalInterface private interface Scenario { void run(Path profile) throws Exception; }
    public static void main(String[] args) throws Exception {
        Map<String,Scenario> scenarios = new LinkedHashMap<>();
        for (boolean server : List.of(false, true)) {
            String scope = server ? "per-server" : "global";
            for (boolean old : List.of(true, false))
                scenarios.put(scope + (old ? "-old-first" : "-new-first"), p -> migration(p, server, old));
            scenarios.put(scope + "-switch-revisit-v1-first", p -> oldPinFirstAfterSwitch(p, server));
        }
        scenarios.put("realms-global", p -> realms(p, false));
        scenarios.put("realms-per-server", p -> realms(p, true));
        scenarios.put("realms-invalid", MigrationTest::invalidRealms);
        scenarios.put("aliases", MigrationTest::aliases);
        scenarios.put("corruption", MigrationTest::corruption);
        Path root = Files.createTempDirectory("tsuauth-migration-");
        int failed = 0;
        try {
            for (var entry : scenarios.entrySet()) {
                try { entry.getValue().run(root.resolve(entry.getKey())); System.out.println("PASS " + entry.getKey()); }
                catch (AssertionError failure) {
                    failed++;
                    System.err.println("FAIL " + entry.getKey() + ": " + failure.getMessage());
                }
            }
        } finally {
            List<Path> files;
            try (var paths = Files.walk(root)) { files = paths.sorted(Comparator.reverseOrder()).toList(); }
            for (Path path : files) Files.delete(path);
        }
        if (failed != 0) throw new AssertionError(failed + " of " + scenarios.size() + " migration scenarios failed");
    }
}
