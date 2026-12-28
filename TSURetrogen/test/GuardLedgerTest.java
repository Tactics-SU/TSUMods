package su.tactics.retrogen;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;

import static java.nio.charset.StandardCharsets.UTF_8;

/** Offline regression; run via build.py with JDK 25 and the classpath described in BUILD.md.
 * No ServerLevel, world or server process. Only temporary admin files are created. */
public final class GuardLedgerTest {
    private static final ChunkPos POS = new ChunkPos(-2, 1);
    private static final String FILE = "ledger.-2.1.v1";
    private static final String POLICY = "{\"allow\":[\"test:a\",\"test:b\"],\"reviewed\":[\"-7,2\",\"3,3\"],\"excluded\":[\"1,1\"]";
    private static final ResourceLocation A = Guard.ruleId("test:a"), B = Guard.ruleId("test:b");
    private static final GuardLedger.BeforeCommit OK = () -> {};

    private static void require(boolean value) { if (!value) throw new AssertionError(); }
    private static void refuse(GuardLedger.BeforeCommit action) throws IOException {
        try { action.check(); } catch (IOException expected) { return; }
        throw new AssertionError("Unexpected success");
    }
    private static Guard.Policy parse(String suffix) throws IOException {
        return Guard.parse((POLICY + suffix + "}").getBytes(UTF_8));
    }
    private static byte[] snapshot(String body) {
        return (GuardLedger.hash(body.getBytes(UTF_8)) + "\n" + body).getBytes(UTF_8);
    }
    private static final String V1 = "tsuretrogen/v1 minecraft:overworld -2,1\n";
    private static final String V2 = "tsuretrogen/v2 minecraft:overworld -2,1\n";

    private static void policy(Path dir) throws IOException {
        var old = parse("");
        require(old.allow().equals(List.of(A, B)) && old.inScope(new ChunkPos(-7, 2)) && !old.inScope(POS));
        require(old.groups().isEmpty());
        String spec = "{\"mode\":\"skip_group_if_any\",\"rules\":[\"test:a\",\"test:b\"]}";
        for (var mode : OreGroups.Mode.values()) {
            var policy = parse(",\"groups\":{\"one\":" + spec.replace("skip_group_if_any",mode.name()) + "}");
            require(policy.groups().get(A).equals(policy.groups().get(B)) && policy.groups().get(B).mode()==mode);
        }
        try { parse(",\"groups\":{\"first\":" + spec + ",\"second\":" + spec + "}"); throw new AssertionError(); }
        catch (IOException ex) { require(ex.getMessage().contains("first") && ex.getMessage().contains("second")); }
        for (String bad : List.of(spec.replace("test:a","test:unknown"), spec.replace("test:a","test:b"),
                spec.replace("skip_group_if_any","other"), spec.replace("\"test:a\",\"test:b\"",""),
                spec.replace("rules","ores"), spec.replace("\"rules\":", "\"rules\":[],\"rules\":")))
            refuse(() -> parse(",\"groups\":{\"bad\":" + bad + "}"));
        var area = parse(",\"reviewedAreas\":[[-1874999,-1874999,1874999,1874999]],\"excludedAreas\":[[2,2,3,3]]");
        require(area.inScope(new ChunkPos(-1874999, 1874999)) && area.inScope(POS));
        require(!area.inScope(new ChunkPos(1875000, 0)) && !area.inScope(new ChunkPos(1, 1)) && !area.inScope(new ChunkPos(3, 3)));
        for (String r : List.of("[2,0,1,3]", "[0,2,3,1]", "[]", "[0,0,1]", "[0,0,1,1,2]", "[0,0,1,1.5]",
                "[0,0,1,1e0]", "[0,0,1,\"1\"]", "[0,0,1,2147483648]", "[-1875000,0,1,1]", "[0,0,1,1],[0,0,1,1]"))
            refuse(() -> parse(",\"reviewedAreas\":[" + r + "]"));
        refuse(() -> parse(",\"reviewedAreas\":[],\"reviewedAreas\":[]"));
        refuse(() -> parse(",\"unknown\":[]"));
        require(GuardLedger.states(dir, POS).isEmpty());
        try (var files = Files.list(dir)) { require(files.findAny().isEmpty()); } // preview did not reserve/create
        Path cfg = dir.resolve("policy.json");
        Files.writeString(cfg, POLICY + "}"); old.verifyCurrent(dir);
        Files.writeString(cfg, POLICY + "} ");
        refuse(() -> GuardLedger.record(dir, POS, Map.of(A, "empty"), false, () -> old.verifyCurrent(dir)));
        try (var files = Files.list(dir)) { require(files.toList().equals(List.of(cfg))); }
    }

    private static void transitions(Path dir) throws IOException {
        Path file = dir.resolve(FILE);
        for (String from : List.of("pending", "skipped_existing", "reserved", "applied", "empty")) {
            for (String to : List.of("skipped_existing", "reserved", "applied", "empty", "pending", "bogus")) {
                for (boolean force : List.of(false, true)) {
                    byte[] before = snapshot(V2 + from + " test:a\n");
                    Files.deleteIfExists(file);
                    if (!from.equals("pending")) Files.write(file, before);
                    boolean valid = (from.equals("pending") && List.of("skipped_existing", "reserved", "empty").contains(to))
                            || (from.equals("skipped_existing") && force && List.of("reserved", "empty").contains(to))
                            || (from.equals("reserved") && to.equals("applied"));
                    var batch = new LinkedHashMap<ResourceLocation,String>();
                    batch.put(B, "empty"); batch.put(A, to); // valid first entry must not leak on any failure
                    GuardLedger.BeforeCommit record = () -> GuardLedger.record(dir, POS, batch, force, OK);
                    if (valid) {
                        record.check(); require(GuardLedger.states(dir, POS).equals(Map.of(A, to, B, "empty")));
                    } else {
                        refuse(record);
                        require(from.equals("pending") ? Files.notExists(file) : Arrays.equals(before, Files.readAllBytes(file)));
                    }
                }
            }
        }
        Files.write(file, snapshot(V1 + "test:a\n"));
        require(GuardLedger.states(dir, POS).equals(Map.of(A, "reserved")));
        require(Arrays.equals(snapshot(V1 + "test:a\n"), Files.readAllBytes(file))); // no eager migration on read
        refuse(() -> GuardLedger.record(dir, POS, Map.of(A, "reserved"), true, OK));
        GuardLedger.reserve(dir, POS, List.of(B)); // legacy reserve wrapper; atomically upgrades both pairs
        require(GuardLedger.states(dir, POS).equals(Map.of(A, "reserved", B, "reserved")));
        require(Arrays.equals(snapshot(V2 + "reserved test:a\nreserved test:b\n"), Files.readAllBytes(file)));
        refuse(() -> GuardLedger.reserve(dir, POS, List.of(A)));
    }

    private static void corrupt(Path dir) throws IOException {
        Path file = dir.resolve(FILE);
        for (String bad : List.of(V1, V1 + "test:a\ntest:a\n", V2 + "pending test:a\n", V2 + "empty test:a\napplied test:a\n",
                V2 + "reserved invalid\n", V2 + "unknown test:a\n", V2 + "empty test:a", V2 + "reserved test:a\n\n",
                V2.replace("-2,1", "2,1") + "empty test:a\n", V2.replace("overworld", "the_nether") + "empty test:a\n")) {
            byte[] data = snapshot(bad); Files.write(file, data);
            refuse(() -> GuardLedger.states(dir, POS));
            refuse(() -> GuardLedger.reserve(dir, POS, List.of(B)));
            require(Arrays.equals(data, Files.readAllBytes(file)));
        }
        byte[] checksum = snapshot(V2 + "reserved test:a\n"); checksum[0] ^= 1;
        Files.write(file, checksum); refuse(() -> GuardLedger.states(dir, POS));
        Files.delete(file); Files.createSymbolicLink(file, dir.resolve("missing"));
        refuse(() -> GuardLedger.record(dir, POS, Map.of(B, "reserved"), false, OK));
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("guard-offline-");
        try {
            policy(dir); transitions(dir); corrupt(dir);
            System.out.println("OK: policy geometry, stale policy, read-only preview, 60 transitions, atomic batch, v1, corruption");
        } finally {
            try (var paths = Files.walk(dir)) {
                for (var path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }
}
