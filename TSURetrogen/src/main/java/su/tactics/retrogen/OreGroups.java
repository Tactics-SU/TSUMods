package su.tactics.retrogen;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import net.minecraft.resources.ResourceLocation;
import java.io.IOException;
import java.util.*;

/** Group names are labels, not world-history keys. Membership is immutable during a preview. */
final class OreGroups {
    enum Mode { skip_group_if_any, per_rule, ignore_presence }
    record Group(String name, Mode mode, List<ResourceLocation> rules) {}
    static Map<ResourceLocation,Group> read(JsonReader json) throws IOException {
        var out = new LinkedHashMap<ResourceLocation,Group>();
        var names = new HashSet<String>();
        json.beginObject();
        while (json.hasNext()) {
            String name = json.nextName();
            if (name.isBlank() || name.chars().anyMatch(Character::isISOControl) || !names.add(name)) throw new IOException("Invalid or duplicate group name: " + name);
            Mode mode = null;
            var rules = new LinkedHashSet<ResourceLocation>();
            var keys = new HashSet<String>();
            json.beginObject();
            while (json.hasNext()) {
                String key = json.nextName();
                if (!keys.add(key)) throw new IOException("Duplicate " + key + " in group " + name);
                switch (key) {
                    case "mode" -> {
                        if (json.peek()!=JsonToken.STRING) throw new IOException("Expected mode in group " + name);
                        mode = Mode.valueOf(json.nextString());
                    }
                    case "rules" -> {
                        json.beginArray();
                        while (json.hasNext()) {
                            if (json.peek()!=JsonToken.STRING) throw new IOException("Expected rule ID in group " + name);
                            var id = Guard.ruleId(json.nextString());
                            if (!rules.add(id)) throw new IOException("Duplicate rule " + id + " in group " + name);
                        }
                        json.endArray();
                    }
                    default -> throw new IOException("Unknown key " + key + " in group " + name);
                }
            }
            json.endObject();
            if (mode==null || rules.isEmpty()) throw new IOException("Group needs mode and nonempty rules: " + name);
            var g = new Group(name, mode, List.copyOf(rules));
            for (var id : rules) {
                var prior = out.putIfAbsent(id,g);
                if (prior!=null) throw new IOException(id + " belongs to both " + prior.name() + " and " + name);
            }
        }
        json.endObject(); return Map.copyOf(out);
    }
}
