package su.tactics.tsuunifiedfluids.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Exercises the startup loader and its real bundled resource; no mod loader or game process. */
public final class RuleSetRegression {
    private static final String STEAM = "mekanism:steam";
    private static final String MI_STEAM = "modern_industrialization:steam";
    private static final String XY_STEAM = "xycraft_machines:steam";
    private static final String NO_BUILTINS = "{\"use_builtin_rules\":false}";

    public static void main(String[] args) throws IOException {
        Path root = Files.createTempDirectory("tsuunifiedfluids-rules-");
        try {
            migration(root.resolve("migration"));
            legacy(root.resolve("legacy"));
            optionalMods(root.resolve("optional"));
            preserveFiles(root.resolve("preservation"));
            compose(root.resolve("composition"));
            conflicts(root.resolve("conflict"), false);
            conflicts(root.resolve("reversed"), true);
            malformed(root.resolve("malformed"));
            siblingCollisions(root.resolve("siblings"));
            System.out.println("RuleSet regression checks passed");
        } finally {
            List<Path> paths;
            try (var walk = Files.walk(root)) {
                paths = walk.sorted(Comparator.reverseOrder()).toList();
            }
            for (Path path : paths) Files.delete(path);
        }
    }

    private static void migration(Path dir) throws IOException {
        Path old = Files.createDirectories(dir).resolve("unifiedfluids.json");
        Path target = dir.resolve("tsuunifiedfluids.json");
        byte[] bytes = ("{\r\n  \"disabled_rules\": [\"mekanism:steam\"]\r\n}\r\n").getBytes(StandardCharsets.UTF_8);
        Files.write(old, bytes);
        check(!RuleSet.startup(dir, id -> true).isMerged(MI_STEAM), "import after first snapshot");
        RuleSet.writeDefaultIfMissing(dir);
        sameBytes(target, bytes);
        sameBytes(old, bytes);
        Path both = Files.createDirectory(dir.resolve("both"));
        Files.writeString(both.resolve("unifiedfluids.json"), "broken legacy");
        local(both, NO_BUILTINS);
        check(RuleSet.startup(both, id -> true).rules().isEmpty(), "legacy config overrode current config");
        sameBytes(both.resolve(RuleSet.FILE_NAME), NO_BUILTINS.getBytes(StandardCharsets.UTF_8));

        Path fresh = dir.resolve("fresh");
        merges(RuleSet.startup(fresh, id -> true), STEAM, MI_STEAM, XY_STEAM);
        RuleSet.writeDefaultIfMissing(fresh);
        check(Files.isRegularFile(fresh.resolve("tsuunifiedfluids.json"))
                && Files.notExists(fresh.resolve("unifiedfluids.json")), "clean install paths");
        Path previous = Files.createDirectories(fresh.resolve("unifiedfluids/pack.d")).resolve("kept.json");
        String rule = document("{\"op\":\"set\",\"canon\":\"pack:kept\",\"merge\":[\"other:kept\"]}");
        Files.writeString(previous, rule);
        rejects(fresh, "kept.json", "tsuunifiedfluids");
        pack(fresh, "kept.json", rule);
        merges(load(fresh), "pack:kept", "other:kept");
        sameBytes(previous, rule.getBytes(StandardCharsets.UTF_8));
    }

    private static void legacy(Path dir) throws IOException {
        RuleSet defaults = load(dir);
        merges(defaults, STEAM, MI_STEAM, XY_STEAM);
        equal(List.of("c:hidden_from_recipe_viewers"), defaults.excludedTags(), "default tags");
        // Keep 0.1.1 semantics for existing saves even with no pack.d installed.
        merges(defaults, "mekanism:oxygen", "modern_industrialization:oxygen", "creatingspace:liquid_oxygen");
        merges(defaults, "mekanism:hydrogen", "modern_industrialization:hydrogen", "creatingspace:liquid_hydrogen");
        RuleSet withoutCS = RuleSet.load(dir, mod -> !mod.equals("creatingspace"));
        check(!withoutCS.isMerged("creatingspace:*"), "absent Creating Space aliases were activated");
        check(withoutCS.rules().stream().noneMatch(r -> r.canon().namespace().equals("creatingspace")),
                "absent Creating Space canon was activated");
        merges(withoutCS, "mekanism:oxygen", "modern_industrialization:oxygen");
        merges(withoutCS, "mekanism:hydrogen", "modern_industrialization:hydrogen");

        Set<String> present = Set.of("mekanism", "xycraft_machines");
        merges(RuleSet.load(dir, present::contains), STEAM, XY_STEAM);
        check(RuleSet.load(dir, "xycraft_machines"::equals).rules().isEmpty(), "absent canon was activated");

        local(dir, NO_BUILTINS);
        equal(List.of(), load(dir).rules(), "use_builtin_rules=false");
        local(dir, """
                {"disabled_builtin_rules":["mekanism:steam"],"alias_excluded_tags":[]}
                """);
        RuleSet disabled = load(dir);
        check(!disabled.isMerged(MI_STEAM), "legacy disabled_builtin_rules ignored");
        merges(disabled, "mekanism:heavy_water", "modern_industrialization:heavy_water");
        equal(List.of(), disabled.excludedTags(), "empty local tag list replaces defaults");

        local(dir, """
                {"alias_excluded_tags":["private:hide"],"rules":[
                    {"canon":"private:steam","merge":["modern_industrialization:steam"]},
                    {"canon":"mekanism:heavy_water","merge":["private:water"]}
                ]}
                """);
        RuleSet overridden = load(dir);
        merges(overridden, STEAM, XY_STEAM); // local ownership moves only this one built-in alias
        merges(overridden, "private:steam", MI_STEAM);
        merges(overridden, "mekanism:heavy_water", "private:water");
        check(!overridden.isMerged("modern_industrialization:heavy_water"), "local set still has old alias");
        equal(List.of("private:hide"), overridden.excludedTags(), "local tags");
    }

    private static void optionalMods(Path dir) throws IOException {
        pack(dir, "creating-space.json", document("""
                {"op":"extend","canon":"mekanism:oxygen","merge":["creatingspace:liquid_oxygen"]}
                """));
        // Mod sets, not counts: no canonical mod => inactive, no source => no suppressions.
        for (Set<String> mods : List.of(Set.of("minecraft", "neoforge", "tsuunifiedfluids"),
                Set.of("create", "creatingspace"), Set.of("modern_industrialization"), Set.of("mekanism"))) {
            check(RuleSet.load(dir, mods::contains).rules().isEmpty(), "unexpected rule in " + mods);
        }
        Set<String> noMI = Set.of("create", "creatingspace", "mekanism");
        merges(RuleSet.load(dir, noMI::contains), "mekanism:oxygen", "creatingspace:liquid_oxygen");
        boolean duplicate = RuleSet.load(dir, noMI::contains).rules().stream()
                .anyMatch(r -> r.merge().stream().anyMatch(m -> m.namespace().equals("modern_industrialization")));
        check(!duplicate, "absent MI still has a suppression");
        local(dir, "{\"disabled_builtin_rules\":[\"mekanism:oxygen\"]}");
        check(!RuleSet.load(dir, noMI::contains).isMerged("creatingspace:liquid_oxygen"), "extend resurrected disabled rule");
        RuleSet snap = RuleSet.startup(dir, noMI::contains);
        local(dir, "{}");
        check(RuleSet.startup(dir, noMI::contains) == snap, "startup reread config mid-registration");
        check(RuleSet.load(dir, noMI::contains).isMerged("creatingspace:liquid_oxygen"), "fresh load reused startup config");
    }

    private static void preserveFiles(Path dir) throws IOException {
        Path local = dir.resolve(RuleSet.FILE_NAME);
        String op = "{\"op\":\"set\",\"canon\":\"pack:kept\",\"merge\":[\"other:kept\"]}";
        Path pack = pack(dir, "private-pack.json", document(op));
        byte[] originalPack = Files.readAllBytes(pack);
        RuleSet.writeDefaultIfMissing(dir);
        byte[] generated = Files.readAllBytes(local);
        RuleSet first = load(dir);
        merges(first, STEAM, MI_STEAM, XY_STEAM);
        merges(first, "pack:kept", "other:kept");
        RuleSet.writeDefaultIfMissing(dir);
        sameBytes(local, generated);

        byte[] originalLocal = "{\r\n \"_readme\": [\"private — keep formatting\"], \"use_builtin_rules\":false\r\n}\r\n"
                .getBytes(StandardCharsets.UTF_8);
        Files.write(local, originalLocal);
        RuleSet.writeDefaultIfMissing(dir);
        RuleSet privateProfile = load(dir);
        merges(privateProfile, "pack:kept", "other:kept");
        check(!privateProfile.isMerged(MI_STEAM), "disabling built-ins should not disable packs");
        sameBytes(local, originalLocal);
        sameBytes(pack, originalPack);
    }

    private static void compose(Path dir) throws IOException {
        String shapeAndDisable = document("""
                {"op":"set","canon":{"fluid":"pack:syrup","flowing":"pack:runny","block":"pack:pool"},
                 "merge":[{"fluid":"other:syrup","flowing":["other:trickle","other:stream"],
                           "block":"other:pool","bucket":null,"type":null},
                          {"fluid":"other:dry","flowing":null,"block":null,"bucket":"other:can"}]},
                {"op":"disable","canon":"mekanism:heavy_water"},
                {"op":"extend","canon":"mekanism:steam","merge":["another:vapor"]}
                """);
        String extraSteam = document("""
                {"op":"extend","canon":"mekanism:steam","merge":["extra:steam"]},
                {"op":"extend","canon":"pack:syrup","merge":["extra:syrup"]}
                """); // pack:syrup's definition sorts AFTER this extension
        Path z = pack(dir, "z-shapes.json", shapeAndDisable);
        Path a = pack(dir, "a-steam.json", extraSteam);
        RuleSet first = load(dir);
        merges(first, STEAM, MI_STEAM, XY_STEAM, "extra:steam", "another:vapor");
        check(!first.isMerged("modern_industrialization:heavy_water"), "pack disable ignored");
        Rule syrup = rule(first, "pack:syrup");
        equal(new FluidRef("pack:syrup", List.of("pack:runny"), "pack:pool", null, null), syrup.canon(), "custom canon");
        merges(first, "pack:syrup", "other:syrup", "other:dry", "extra:syrup");
        equal(Set.of(new FluidRef("extra:syrup", List.of("extra:flowing_syrup", "extra:syrup_flowing"),
                                  "extra:syrup", "extra:syrup_bucket", "extra:syrup"),
                     new FluidRef("other:syrup", List.of("other:trickle", "other:stream"), "other:pool", null, null),
                     new FluidRef("other:dry", List.of(), null, "other:can", "other:dry")),
                Set.copyOf(syrup.merge()), "custom aliases");

        Files.delete(a);
        Files.delete(z);
        pack(dir, "a-steam.json", extraSteam);
        pack(dir, "z-shapes.json", shapeAndDisable);
        equal(first.rules(), load(dir).rules(), "composition depends on file creation order");

        local(dir, "{\"rules\":[{\"canon\":\"pack:syrup\",\"merge\":[\"private:syrup\"]}]}");
        merges(load(dir), "pack:syrup", "private:syrup");
    }

    private static void conflicts(Path dir, boolean reverse) throws IOException {
        local(dir, NO_BUILTINS);
        String one = document("{\"op\":\"set\",\"canon\":\"pack:one\",\"merge\":[\"other:shared\"]}");
        String two = document("{\"op\":\"set\",\"canon\":\"pack:two\",\"merge\":[\"other:shared\"]}");
        // Swap the actual filenames/lexical order, not just the directory insertion order.
        pack(dir, "a.json", reverse ? two : one);
        pack(dir, "z.json", reverse ? one : two);
        rejects(dir, "a.json", "z.json", "other:shared");
        local(dir, "{\"use_builtin_rules\":false,\"disabled_rules\":[\"pack:two\"]}");
        RuleSet resolved = load(dir);
        equal(1, resolved.rules().size(), "local disable must resolve pack conflict");
        merges(resolved, "pack:one", "other:shared");

        // Separate ambiguity: competing full definitions of the SAME canon, with no shared merge ids.
        local(dir, NO_BUILTINS);
        String replacement = document("{\"op\":\"set\",\"canon\":\"pack:one\",\"merge\":[\"other:replacement\"]}");
        pack(dir, "a.json", reverse ? replacement : one);
        pack(dir, "z.json", reverse ? one : replacement);
        rejects(dir, "a.json", "z.json", "pack:one");
    }

    private static void malformed(Path dir) throws IOException {
        pack(dir, "broken.json", "{\"format\":1,\"rules\":[");
        rejects(dir, "broken.json");
        pack(dir, "broken.json", document("{\"op\":\"typo\",\"canon\":\"pack:x\",\"merge\":[\"other:x\"]}"));
        rejects(dir, "broken.json");
        pack(dir, "broken.json", document("{\"op\":\"set\",\"canon\":\"pack:x\",\"merge\":[{\"fluid\":42}]}"));
        rejects(dir, "broken.json", "merge[0]");
        pack(dir, "broken.json", "{\"format\":2,\"rules\":[]}");
        rejects(dir, "broken.json", "format");
        pack(dir, "broken.json", "{\"format\":1,\"priority\":999,\"rules\":[]}");
        rejects(dir, "broken.json", "priority"); // even integer priorities are not part of format 1
    }

    private static void siblingCollisions(Path dir) throws IOException {
        local(dir, NO_BUILTINS);
        for (String member : List.of("flowing", "block", "bucket", "type")) {
            String template = "{\"op\":\"set\",\"canon\":\"pack:%1$s\",\"merge\":[{\"fluid\":\"other:%1$s\",\"%2$s\":\"other:clash\"}]}";
            pack(dir, "one.json", document(template.formatted("one", member)));
            pack(dir, "two.json", document(template.formatted("two", member)));
            rejects(dir, "one.json", "two.json", "other:clash");
        }
        // A conventional flowing alias and another source fluid occupy the SAME registry.
        pack(dir, "one.json", document("{\"op\":\"set\",\"canon\":\"pack:one\",\"merge\":[\"other:water\"]}"));
        pack(dir, "two.json", document("{\"op\":\"set\",\"canon\":\"pack:two\",\"merge\":[\"other:flowing_water\"]}"));
        rejects(dir, "one.json", "two.json", "other:flowing_water");
        // But the same spelling for a block and an item is legal.
        pack(dir, "one.json", document("{\"op\":\"set\",\"canon\":\"pack:one\",\"merge\":[{\"fluid\":\"other:a\",\"block\":\"other:shared\"}]}"));
        pack(dir, "two.json", document("{\"op\":\"set\",\"canon\":\"pack:two\",\"merge\":[{\"fluid\":\"other:b\",\"bucket\":\"other:shared\"}]}"));
        RuleSet valid = load(dir);
        merges(valid, "pack:one", "other:a");
        merges(valid, "pack:two", "other:b");
    }

    private static RuleSet load(Path dir) {
        return RuleSet.load(dir, ignored -> true);
    }

    private static void rejects(Path dir, String... diagnosticParts) {
        try {
            load(dir);
        } catch (RuntimeException expected) {
            StringBuilder message = new StringBuilder();
            for (Throwable t = expected; t != null; t = t.getCause()) message.append(t).append('\n');
            for (String part : diagnosticParts) check(message.indexOf(part) >= 0, "missing '" + part + "' in: " + message);
            return;
        }
        throw new AssertionError("expected startup rejection for " + dir + ": " + Arrays.toString(diagnosticParts));
    }

    private static String document(String operations) {
        return "{\"format\":1,\"rules\":[" + operations + "]}\n";
    }

    private static Path pack(Path dir, String name, String text) throws IOException {
        return Files.writeString(Files.createDirectories(dir.resolve("tsuunifiedfluids/pack.d")).resolve(name), text);
    }

    private static void local(Path dir, String text) throws IOException {
        Files.writeString(Files.createDirectories(dir).resolve(RuleSet.FILE_NAME), text);
    }

    private static Rule rule(RuleSet set, String canon) {
        List<Rule> found = set.rules().stream().filter(r -> canon.equals(r.canon().fluid())).toList();
        equal(1, found.size(), "expected one active rule for " + canon + " in " + set.rules());
        return found.getFirst();
    }

    private static List<String> ids(Rule rule) {
        return rule.merge().stream().map(FluidRef::fluid).toList();
    }

    private static void merges(RuleSet set, String canon, String... expected) {
        equal(Arrays.stream(expected).sorted().toList(), ids(rule(set, canon)).stream().sorted().toList(), "merge for " + canon);
    }

    private static void sameBytes(Path file, byte[] expected) throws IOException {
        check(Arrays.equals(expected, Files.readAllBytes(file)), "file rewritten: " + file);
    }

    private static void equal(Object expected, Object actual, String context) {
        check(expected.equals(actual), context + ": expected " + expected + ", got " + actual);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
