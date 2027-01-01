package su.tactics.tsuwrench;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Raw class files only. In particular, never ask the transforming loader to define/probe a class. */
final class MachineBytecode {
    private static final int MAX_CLASS = 2 * 1024 * 1024;
    private interface Source { InputStream open(String entry) throws IOException; }
    private final Source source;
    private final Map<String, ClassNode> classes = new HashMap<>();

    private MachineBytecode(Source source) { this.source = source; }

    static MachineBytecode fromPaths(Function<String, Path> resources) {
        return new MachineBytecode(entry -> {
            Path path = resources.apply(entry);
            if (path == null) throw new IOException("No discovered resource " + entry);
            return Files.newInputStream(path);
        });
    }

    static MachineBytecode fromZip(ZipFile zip) {
        return new MachineBytecode(entry -> {
            var member = zip.getEntry(entry);
            if (member == null) throw new IOException("Missing " + entry);
            return zip.getInputStream(member);
        });
    }

    ClassNode type(String name) throws IOException {
        var cached = classes.get(name);
        if (cached != null) return cached;
        try (var in = source.open(name + ".class")) {
            var type = readClass(in);
            need(name.equals(type.name), "class entry does not declare " + name);
            classes.put(name, type);
            return type;
        }
    }

    static ClassNode readClass(InputStream in) throws IOException {
        return readClass(in, 0);
    }

    static ClassNode readClass(InputStream in, int flags) throws IOException {
        var bytes = in.readNBytes(MAX_CLASS + 1);
        need(bytes.length <= MAX_CLASS, "class entry exceeds read limit");
        var type = new ClassNode();
        new ClassReader(bytes).accept(type, flags | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return type;
    }

    static void need(boolean condition, String reason) throws IOException {
        if (!condition) throw new IOException(reason);
    }

    static String obj(String name) { return "L" + name + ";"; }

    static AnnotationNode annotation(List<AnnotationNode> visible, List<AnnotationNode> invisible, String desc) {
        for (var list : List.of(visible == null ? List.<AnnotationNode>of() : visible,
                invisible == null ? List.<AnnotationNode>of() : invisible)) {
            for (var a : list) if (a.desc.equals(desc)) return a;
        }
        return null;
    }

    static Object value(AnnotationNode a, String key) {
        if (a != null && a.values != null) {
            for (int k = 0; k < a.values.size(); k += 2) if (key.equals(a.values.get(k))) return a.values.get(k + 1);
        }
        return null;
    }

    static List<String> mixinTargets(ClassNode type) throws IOException {
        var a = annotation(type.visibleAnnotations, type.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Mixin;");
        if (a == null) return List.of();
        var targets = new ArrayList<String>();
        if (value(a, "value") instanceof List<?> values) {
            for (Object v : values) {
                need(v instanceof Type t && t.getSort() == Type.OBJECT, "malformed mixin target in " + type.name);
                targets.add(((Type) v).getInternalName());
            }
        }
        if (value(a, "targets") instanceof List<?> names) {
            for (Object name : names) {
                need(name instanceof String s && !s.isBlank(), "malformed mixin target in " + type.name);
                targets.add(((String) name).replace('.', '/'));
            }
        }
        need(!targets.isEmpty(), "mixin without targets: " + type.name);
        return targets;
    }

    static MethodNode find(ClassNode type, String name, String desc) {
        return type.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst().orElse(null);
    }

    static MethodNode method(ClassNode type, String name, String desc, int required, int forbidden) throws IOException {
        var m = find(type, name, desc);
        need(m != null && (m.access & required) == required && (m.access & forbidden) == 0,
                "missing or changed method " + type.name + "." + name + desc);
        return m;
    }

    static void field(ClassNode type, String name, String desc, int required, int forbidden) throws IOException {
        need(type.fields.stream().anyMatch(f -> f.name.equals(name) && f.desc.equals(desc)
                        && (f.access & required) == required && (f.access & forbidden) == 0),
                "missing or changed field " + type.name + "." + name + ":" + desc);
    }

    static Code code(ClassNode type, String name, String desc, int required, int forbidden) throws IOException {
        return new Code(type.name, method(type, name, desc, required, forbidden));
    }

    static Code injected(ClassNode type, String name, String desc, int required, int forbidden) throws IOException {
        // Our name-only selectors must continue to identify one method (including @WrapMethod).
        need(type.methods.stream().filter(m -> m.name.equals(name)).count() == 1,
                "ambiguous or missing mixin target " + type.name + "." + name);
        return code(type, name, desc, required, forbidden);
    }

    static Predicate<AbstractInsnNode> op(int opcode) { return i -> i.getOpcode() == opcode; }
    static Predicate<AbstractInsnNode> var(int opcode, int slot) {
        return i -> i instanceof VarInsnNode v && v.getOpcode() == opcode && v.var == slot;
    }
    static Predicate<AbstractInsnNode> call(int opcode, String owner, String name, String desc) {
        return i -> i instanceof MethodInsnNode m && m.getOpcode() == opcode && m.owner.equals(owner)
                && m.name.equals(name) && m.desc.equals(desc);
    }
    static Predicate<AbstractInsnNode> member(int opcode, String owner, String name, String desc) {
        return i -> i instanceof FieldInsnNode f && f.getOpcode() == opcode && f.owner.equals(owner)
                && f.name.equals(name) && f.desc.equals(desc);
    }
    static Predicate<AbstractInsnNode> typeInsn(int opcode, String type) {
        return i -> i instanceof TypeInsnNode t && t.getOpcode() == opcode && t.desc.equals(type);
    }
    static Predicate<AbstractInsnNode> constant(Object value) {
        return i -> i instanceof LdcInsnNode c && value.equals(c.cst);
    }

    static final class Code {
        final String where;
        final MethodNode method;
        final List<AbstractInsnNode> insns = new ArrayList<>();

        Code(String owner, MethodNode method) {
            this.where = owner + "." + method.name + method.desc;
            this.method = method;
            for (var i : method.instructions) if (i.getOpcode() > 0) insns.add(i); // ignore labels/frames/NOPs
        }

        void check(boolean ok, String reason) throws IOException { need(ok, where + ": " + reason); }
        int count(Predicate<AbstractInsnNode> test) { return (int) insns.stream().filter(test).count(); }

        int once(Predicate<AbstractInsnNode> test, String purpose) throws IOException {
            check(count(test) == 1, "expected one " + purpose);
            for (int n = 0; n < insns.size(); n++) if (test.test(insns.get(n))) return n;
            throw new AssertionError();
        }

        int target(int jump) {
            if (jump < 0 || jump >= insns.size() || !(insns.get(jump) instanceof JumpInsnNode j)) return -1;
            return nextOpcode(j.label);
        }

        private int nextOpcode(AbstractInsnNode i) {
            while (i != null && i.getOpcode() <= 0) i = i.getNext();
            return i == null ? insns.size() : insns.indexOf(i);
        }

        /** Require an effect on every normal return from a particular branch. */
        void requireOnReturn(int start, int effect, String reason) throws IOException {
            check(method.tryCatchBlocks.isEmpty() && start >= 0 && effect >= 0, reason);
            var pending = new ArrayDeque<Integer>();
            pending.add(start);
            var visited = new boolean[insns.size()];
            while (!pending.isEmpty()) {
                int next = pending.removeFirst();
                check(next >= 0 && next < insns.size(), reason);
                if (next == effect || visited[next]) continue;
                visited[next] = true;
                var i = insns.get(next);
                int opcode = i.getOpcode();
                check(opcode < org.objectweb.asm.Opcodes.IRETURN || opcode > org.objectweb.asm.Opcodes.RETURN, reason);
                if (opcode == org.objectweb.asm.Opcodes.ATHROW) continue;
                if (i instanceof LookupSwitchInsnNode s) {
                    pending.add(nextOpcode(s.dflt));
                    for (var label : s.labels) pending.add(nextOpcode(label));
                } else if (i instanceof TableSwitchInsnNode s) {
                    pending.add(nextOpcode(s.dflt));
                    for (var label : s.labels) pending.add(nextOpcode(label));
                } else {
                    if (i instanceof JumpInsnNode) pending.add(target(next));
                    if (opcode != org.objectweb.asm.Opcodes.GOTO) pending.add(next + 1);
                }
            }
        }

        @SafeVarargs
        final boolean matches(int offset, Predicate<AbstractInsnNode>... steps) {
            if (offset < 0 || offset + steps.length > insns.size()) return false;
            for (int n = 0; n < steps.length; n++) if (!steps[n].test(insns.get(offset + n))) return false;
            return true;
        }

        @SafeVarargs
        final void exact(String reason, Predicate<AbstractInsnNode>... steps) throws IOException {
            check(method.tryCatchBlocks.isEmpty() && insns.size() == steps.length && matches(0, steps), reason);
        }

        @SafeVarargs
        final void order(String reason, Predicate<AbstractInsnNode>... steps) throws IOException {
            int n = 0;
            for (var i : insns) if (steps[n].test(i) && ++n == steps.length) return;
            check(false, reason);
        }

        /** CompoundTag key at a concrete reader/writer, allowing a value-producing expression for put*. */
        void key(String tag, String key, String operation, String desc) throws IOException {
            var codec = call(org.objectweb.asm.Opcodes.INVOKEVIRTUAL, tag, operation, desc);
            boolean put = operation.startsWith("put");
            for (int k = 0; k < insns.size(); k++) {
                if (!constant(key).test(insns.get(k))) continue;
                for (int n = k + 1; n < insns.size(); n++) {
                    var i = insns.get(n);
                    if (codec.test(i)) return;
                    if (!put || i instanceof LdcInsnNode || i instanceof JumpInsnNode
                            || i instanceof MethodInsnNode m && m.owner.equals(tag)) break;
                }
            }
            check(false, operation + " for NBT key " + key);
        }
    }
}
