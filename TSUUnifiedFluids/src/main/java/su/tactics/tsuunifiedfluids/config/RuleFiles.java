package su.tactics.tsuunifiedfluids.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Rule reads are side-effect free. Only startup may import the previous private config. */
final class RuleFiles {
    private static final String BUILTIN = "/tsuunifiedfluids/builtin_rules.json";
    private static final String PACK = "tsuunifiedfluids/pack.d";

    private RuleFiles() {}

    static void migrateLocal(Path dir) {
        Path old = dir.resolve("unifiedfluids.json");
        Path current = dir.resolve(RuleSet.FILE_NAME);
        if (Files.exists(current) || Files.notExists(old)) return;
        try {
            // Publish only a complete file, without replacing an independently created config.
            byte[] original = Files.readAllBytes(old);
            Path tmp = Files.createTempFile(dir, RuleSet.FILE_NAME, ".tmp");
            try {
                Files.write(tmp, original);
                Files.move(tmp, current);
            } catch (java.nio.file.FileAlreadyExistsException race) {
                if (!Files.isRegularFile(current)) throw race;
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            throw new IllegalStateException("TSUUnifiedFluids: cannot import " + old + " into " + current, e);
        }
    }

    // Managed files belong to the pack, not to the private config importer. Never silently
    // drop existing rules on a manual JAR-only upgrade, or read two layers at once.
    private static void checkPackUpgrade(Path dir, Path packDir) {
        Path oldPack = dir.resolve("unifiedfluids/pack.d");
        if (Files.notExists(oldPack)) return;
        try (var entries = Files.newDirectoryStream(oldPack, "*.json")) {
            for (Path old : entries) {
                if (!Files.isRegularFile(packDir.resolve(old.getFileName()))) {
                    throw new IllegalStateException("TSUUnifiedFluids: move legacy pack rule " + old + " to " + packDir);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("TSUUnifiedFluids: cannot inspect " + oldPack, e);
        }
    }

    static RuleSet load(Path dir, Predicate<String> loaded) {
        Path cfg = dir.resolve(RuleSet.FILE_NAME);
        RuleParser.Local local = RuleParser.local(Files.notExists(cfg) ? new JsonObject() : read(cfg));
        InputStream in = RuleFiles.class.getResourceAsStream(BUILTIN);
        if (in == null) {
            throw new IllegalStateException("TSUUnifiedFluids: missing " + BUILTIN);
        }
        JsonObject builtin = read(new InputStreamReader(in, StandardCharsets.UTF_8), BUILTIN);
        List<RuleParser.Operation> defaults = RuleParser.builtin(builtin, BUILTIN);
        List<RuleParser.Operation> pack = new ArrayList<>();
        Path packDir = dir.resolve(PACK);
        checkPackUpgrade(dir, packDir);
        if (!Files.notExists(packDir)) {
            try (var entries = Files.newDirectoryStream(packDir, "*.json")) {
                List<Path> files = new ArrayList<>();
                entries.forEach(files::add);
                // Stable diagnostics, not precedence: operations are composed by canon below.
                for (Path file : files.stream().sorted().toList()) {
                    pack.addAll(RuleParser.pack(read(file), PACK + "/" + file.getFileName()));
                }
            } catch (IOException | java.nio.file.DirectoryIteratorException e) {
                throw new IllegalStateException("TSUUnifiedFluids: cannot list " + packDir, e);
            }
        }
        return RuleCompiler.compile(defaults, pack, local, loaded);
    }

    private static JsonObject read(Path file) {
        try {
            return read(Files.newBufferedReader(file, StandardCharsets.UTF_8), file.toString());
        } catch (IOException e) {
            throw new IllegalStateException("TSUUnifiedFluids: cannot open " + file, e);
        }
    }

    private static JsonObject read(Reader input, String origin) {
        try (JsonReader r = new JsonReader(input)) {
            JsonElement root = value(r, 0);
            if (!root.isJsonObject() || r.peek() != JsonToken.END_DOCUMENT) {
                throw new IOException("expected exactly one JSON object");
            }
            return root.getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("TSUUnifiedFluids: " + origin + ": " + e.getMessage(), e);
        }
    }

    // JsonParser silently overwrites duplicate object members (including canon, merge, op).
    private static JsonElement value(JsonReader r, int depth) throws IOException {
        if (depth > 64) throw new IOException("excessive nesting at " + r.getPath());
        return switch (r.peek()) {
            case BEGIN_OBJECT -> {
                JsonObject obj = new JsonObject();
                r.beginObject();
                while (r.hasNext()) {
                    String key = r.nextName();
                    if (obj.has(key)) throw new IOException("duplicate member at " + r.getPath());
                    obj.add(key, value(r, depth + 1));
                }
                r.endObject();
                yield obj;
            }
            case BEGIN_ARRAY -> {
                JsonArray arr = new JsonArray();
                r.beginArray();
                while (r.hasNext()) arr.add(value(r, depth + 1));
                r.endArray();
                yield arr;
            }
            case STRING -> new JsonPrimitive(r.nextString());
            case NUMBER -> new JsonPrimitive(new BigDecimal(r.nextString()));
            case BOOLEAN -> new JsonPrimitive(r.nextBoolean());
            case NULL -> { r.nextNull(); yield JsonNull.INSTANCE; }
            default -> throw new IOException("expected a value at " + r.getPath());
        };
    }
}
