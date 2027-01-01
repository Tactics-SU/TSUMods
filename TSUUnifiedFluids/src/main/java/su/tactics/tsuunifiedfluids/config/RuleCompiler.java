package su.tactics.tsuunifiedfluids.config;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import su.tactics.tsuunifiedfluids.config.RuleParser.Local;
import su.tactics.tsuunifiedfluids.config.RuleParser.Op;
import su.tactics.tsuunifiedfluids.config.RuleParser.Operation;

/** Compose whole groups first, check ownership in registry space, then apply mod presence. */
final class RuleCompiler {
    private static final Logger LOG = LoggerFactory.getLogger("TSUUnifiedFluids");

    private RuleCompiler() {}

    private record Member(FluidRef ref, String position, String origin) {}

    private static class Group {
        final Operation definition;
        final Map<String, Member> members = new TreeMap<>();

        Group(Operation definition) {
            this.definition = definition;
            add(definition);
        }

        void add(Operation op) {
            for (int i = 0; i < op.merge().size(); i++) {
                FluidRef ref = op.merge().get(i);
                String at = op.origin() + ".merge[" + i + "]";
                Member prior = members.putIfAbsent(ref.fluid(), new Member(ref, at, op.origin()));
                if (prior != null && !prior.ref().equals(ref)) {
                    throw conflict("incompatible definitions of " + ref.fluid() + " in " + op.canon().fluid(),
                            prior.position(), at);
                }
            }
        }
    }

    static RuleSet compile(List<Operation> defaults, List<Operation> pack, Local local, Predicate<String> loaded) {
        Map<String, Group> groups = definitions(defaults);
        // Remember which builtin groups really exist, even when the entire catalogue is switched off.
        Set<String> catalogue = Set.copyOf(groups.keySet());
        groups.keySet().removeIf(id -> !local.useBuiltin() || local.disabledBuiltin().containsKey(id));
        applyPack(groups, catalogue, pack);

        Map<String, Group> replacements = definitions(local.rules());
        for (var disabled : local.disabled().entrySet()) {
            String id = disabled.getKey();
            Group replaced = replacements.get(id);
            if (replaced != null) {
                throw conflict("both set and disabled: " + id, replaced.definition.origin(), disabled.getValue());
            }
            groups.remove(id);
        }
        // Legacy explicit rules can move a source out of a lower-priority group, not just replace a canon.
        Set<String> moved = new HashSet<>();
        replacements.values().forEach(g -> moved.addAll(g.members.keySet()));
        groups.values().forEach(g -> g.members.keySet().removeAll(moved));
        groups.putAll(replacements);

        validateOwnership(groups);
        List<Rule> active = new ArrayList<>();
        for (Group group : groups.values()) {
            FluidRef canon = group.definition.canon();
            if (!loaded.test(canon.namespace())) continue;
            List<FluidRef> members = new ArrayList<>();
            Set<String> origins = new TreeSet<>();
            origins.add(group.definition.origin());
            for (Member member : group.members.values()) {
                if (loaded.test(member.ref().namespace())) {
                    members.add(member.ref());
                    origins.add(member.origin());
                }
            }
            if (!members.isEmpty()) active.add(new Rule(canon, members, String.join(", ", origins)));
        }
        return new RuleSet(active, local.tags());
    }

    private static Map<String, Group> definitions(List<Operation> ops) {
        Map<String, Group> out = new TreeMap<>();
        for (Operation op : ops) {
            String id = op.canon().fluid();
            Group prior = out.putIfAbsent(id, new Group(op));
            if (prior != null) throw conflict("duplicate definition of " + id, prior.definition.origin(), op.origin());
        }
        return out;
    }

    private static void applyPack(Map<String, Group> groups, Set<String> catalogue, List<Operation> pack) {
        Map<String, List<Operation>> byCanon = new TreeMap<>();
        for (Operation op : pack) byCanon.computeIfAbsent(op.canon().fluid(), k -> new ArrayList<>()).add(op);
        for (var entry : byCanon.entrySet()) {
            String id = entry.getKey();
            Operation full = null;
            List<Operation> extensions = new ArrayList<>();
            for (Operation op : entry.getValue()) {
                if (op.op() == Op.EXTEND) extensions.add(op);
                else if (full == null) full = op;
                else throw conflict("multiple pack set/disable operations for " + id, full.origin(), op.origin());
            }
            if (full != null) {
                if (full.op() == Op.DISABLE) {
                    if (!extensions.isEmpty()) {
                        throw conflict("both disabled and extended: " + id, full.origin(), extensions.get(0).origin());
                    }
                    groups.remove(id);
                    continue;
                }
                groups.put(id, new Group(full));
            }
            Group base = groups.get(id);
            for (Operation extension : extensions) {
                if (base != null) base.add(extension);
                else if (catalogue.contains(id)) LOG.info("{}: skipping extension of disabled builtin {}", extension.origin(), id);
                else throw RuleParser.invalid(extension.origin(), "cannot extend unknown group " + id);
            }
        }
    }

    private record Key(String registry, String id) {}

    private static void validateOwnership(Map<String, Group> groups) {
        Map<Key, String> claimed = new HashMap<>();
        // Known canonical targets may be shared (e.g. a common fluid type), but must never be suppressed.
        // Unspecified canonical siblings are resolved from the registry by the adapter, not guessed here.
        for (Group group : groups.values()) {
            claimRef(claimed, group.definition.canon(), group.definition.origin() + ".canon", true);
        }
        for (Group group : groups.values()) {
            for (Member member : group.members.values()) claimRef(claimed, member.ref(), member.position(), false);
        }
    }

    private static void claimRef(Map<Key, String> claimed, FluidRef ref, String at, boolean target) {
        claim(claimed, "fluid", ref.fluid(), at + ".fluid", target);
        for (int i = 0; i < ref.flowing().size(); i++) {
            claim(claimed, "fluid", ref.flowing().get(i), at + ".flowing[" + i + "]", target);
        }
        claim(claimed, "block", ref.block(), at + ".block", target);
        claim(claimed, "item", ref.bucket(), at + ".bucket", target);
        claim(claimed, "fluid_type", ref.type(), at + ".type", target);
    }

    private static void claim(Map<Key, String> claimed, String registry, String id, String at, boolean target) {
        if (id == null) return;
        String prior = claimed.putIfAbsent(new Key(registry, id), at);
        if (prior != null && !target) throw conflict("conflicting claims to " + registry + " " + id, prior, at);
    }

    private static IllegalStateException conflict(String message, String a, String b) {
        return RuleParser.invalid(a, message + " (also at " + b + ")");
    }
}
