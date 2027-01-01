package su.tactics.tsuunifiedfluids.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Schema and resource-id checks, without mod-list or registry dependencies. */
final class RuleParser {
    enum Op { SET, EXTEND, DISABLE }
    record Operation(Op op, FluidRef canon, List<FluidRef> merge, String origin) {}
    record Local(boolean useBuiltin, Map<String, String> disabledBuiltin, Map<String, String> disabled,
                 List<Operation> rules, List<String> tags) {}

    private static final Pattern ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    private RuleParser() {}

    static Local local(JsonObject root) {
        String at = RuleSet.FILE_NAME;
        fields(root, at, "_readme", "use_builtin_rules", "disabled_builtin_rules", "disabled_rules", "rules", "alias_excluded_tags");
        boolean builtin = true;
        if (root.has("use_builtin_rules")) {
            JsonElement e = root.get("use_builtin_rules");
            if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isBoolean()) {
                throw invalid(at + ".use_builtin_rules", "expected a boolean");
            }
            builtin = e.getAsBoolean();
        }
        return new Local(builtin, ids(root, at, "disabled_builtin_rules"), ids(root, at, "disabled_rules"),
                root.has("rules") ? rules(root, at, false) : List.of(),
                root.has("alias_excluded_tags") ? List.copyOf(ids(root, at, "alias_excluded_tags").keySet())
                        : RuleSet.DEFAULT_EXCLUDED_TAGS);
    }

    static List<Operation> builtin(JsonObject root, String at) {
        fields(root, at, "_readme", "rules");
        return rules(root, at, false);
    }

    static List<Operation> pack(JsonObject root, String at) {
        fields(root, at, "_readme", "format", "rules");
        JsonElement format = root.get("format");
        if (format == null || !format.isJsonPrimitive() || !format.getAsJsonPrimitive().isNumber()
                || !"1".equals(format.getAsString())) {
            throw invalid(at + ".format", "expected format 1");
        }
        return rules(root, at, true);
    }

    private static List<Operation> rules(JsonObject root, String at, boolean pack) {
        JsonArray arr = array(root.get("rules"), at + ".rules");
        List<Operation> out = new ArrayList<>();
        for (int i = 0; i < arr.size(); i++) {
            String pos = at + ".rules[" + i + "]";
            JsonObject rule = object(arr.get(i), pos);
            Op op = Op.SET;
            if (pack) {
                op = switch (string(rule.get("op"), pos + ".op")) {
                    case "set" -> Op.SET;
                    case "extend" -> Op.EXTEND;
                    case "disable" -> Op.DISABLE;
                    default -> throw invalid(pos + ".op", "expected set, extend, or disable");
                };
                if (op == Op.DISABLE) fields(rule, pos, "op", "canon");
                else fields(rule, pos, "op", "canon", "merge");
            } else {
                fields(rule, pos, "canon", "merge");
            }
            // Only a full definition can override canonical sibling ids.
            FluidRef canon = op == Op.SET ? ref(rule.get("canon"), true, pos + ".canon")
                    : FluidRef.canonical(id(rule.get("canon"), pos + ".canon"));
            List<FluidRef> merge = new ArrayList<>();
            if (op != Op.DISABLE) {
                JsonArray entries = array(rule.get("merge"), pos + ".merge");
                if (pack && entries.isEmpty()) throw invalid(pos + ".merge", "expected at least one source");
                Map<String, String> seen = new LinkedHashMap<>();
                for (int j = 0; j < entries.size(); j++) {
                    String loc = pos + ".merge[" + j + "]";
                    FluidRef m = ref(entries.get(j), false, loc);
                    unique(seen, m.fluid(), loc);
                    merge.add(m);
                }
            }
            out.add(new Operation(op, canon, List.copyOf(merge), pos));
        }
        return out;
    }

    private static FluidRef ref(JsonElement e, boolean canonical, String at) {
        JsonObject o = e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
        String fluid = o == null ? id(e, at) : id(o.get("fluid"), at + ".fluid");
        FluidRef base = canonical ? FluidRef.canonical(fluid) : FluidRef.derived(fluid);
        if (o == null) return base;
        fields(o, at, "fluid", "flowing", "block", "bucket", "type");
        List<String> flowing = base.flowing();
        if (o.has("flowing")) {
            JsonElement f = o.get("flowing");
            if (f.isJsonNull()) flowing = List.of();
            else if (f.isJsonArray()) flowing = List.copyOf(ids(o, at, "flowing").keySet());
            else flowing = List.of(id(f, at + ".flowing"));
        }
        return new FluidRef(fluid, flowing, sibling(o, at, "block", base.block()),
                sibling(o, at, "bucket", base.bucket()), sibling(o, at, "type", base.type()));
    }

    private static String sibling(JsonObject o, String at, String key, String fallback) {
        JsonElement e = o.get(key);
        return e == null ? fallback : e.isJsonNull() ? null : id(e, at + "." + key);
    }

    private static Map<String, String> ids(JsonObject obj, String at, String key) {
        Map<String, String> out = new LinkedHashMap<>();
        if (obj.has(key)) {
            JsonArray arr = array(obj.get(key), at + "." + key);
            for (int i = 0; i < arr.size(); i++) {
                String pos = at + "." + key + "[" + i + "]";
                unique(out, id(arr.get(i), pos), pos);
            }
        }
        return out;
    }

    private static void unique(Map<String, String> seen, String id, String at) {
        String first = seen.putIfAbsent(id, at);
        if (first != null) throw invalid(at, "duplicate " + id + " (also at " + first + ")");
    }

    private static void fields(JsonObject obj, String at, String... allowed) {
        Set<String> names = Set.of(allowed);
        for (String key : obj.keySet()) {
            if (!names.contains(key)) throw invalid(at + "." + key, "unknown field");
        }
    }

    private static JsonObject object(JsonElement e, String at) {
        if (e == null || !e.isJsonObject()) throw invalid(at, "expected an object");
        return e.getAsJsonObject();
    }

    private static JsonArray array(JsonElement e, String at) {
        if (e == null || !e.isJsonArray()) throw invalid(at, "expected an array");
        return e.getAsJsonArray();
    }

    private static String string(JsonElement e, String at) {
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
            throw invalid(at, "expected a string");
        }
        return e.getAsString();
    }

    private static String id(JsonElement e, String at) {
        String id = string(e, at);
        if (!ID.matcher(id).matches()) throw invalid(at, "invalid namespaced id '" + id + "'");
        return id;
    }

    static IllegalStateException invalid(String at, String message) {
        return new IllegalStateException("TSUUnifiedFluids: " + at + ": " + message);
    }
}
