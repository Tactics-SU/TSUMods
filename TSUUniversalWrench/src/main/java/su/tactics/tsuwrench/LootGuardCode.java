package su.tactics.tsuwrench;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

/** Fingerprint the instructions reachable under an explicitly audited branch assumption.
 * An omitted edge is valid only when the corresponding live predicate in PinnedLootExclusions holds.
 * This is not a class/ZIP checksum, an emulator, or permission to call a loot modifier. */
final class LootGuardCode {
    private static final int FLAGS = Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNCHRONIZED;

    static MethodNode method(InputStream source, String owner, String name, String descriptor) throws IOException {
        var node = new ClassNode();
        new ClassReader(source).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (!node.name.equals(owner)) throw new IllegalArgumentException("Wrong class resource: " + node.name);
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(descriptor)).findFirst().orElseThrow();
    }

    /** Cut keys are (covered instruction ordinal * 2 + edge); edge 0 is fallthrough, 1 is jump. */
    static String fingerprint(MethodNode method, Set<Integer> cuts) throws IOException {
        if (method.instructions.size() == 0) throw new IllegalArgumentException("Missing method body");
        var order = new ArrayList<AbstractInsnNode>();
        var ids = new IdentityHashMap<AbstractInsnNode, Integer>();
        int remaining = cuts.size();
        id(method.instructions.getFirst(), order, ids);
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            out.writeInt(method.access & FLAGS);
            for (int i = 0; i < order.size(); i++) {
                var insn = order.get(i);
                int opcode = insn.getOpcode();
                out.writeInt(opcode);
                switch (insn) {
                    case InsnNode ignored -> { }
                    case IntInsnNode n -> out.writeInt(n.operand);
                    case VarInsnNode n -> out.writeInt(n.var);
                    case TypeInsnNode n -> out.writeUTF(n.desc);
                    case FieldInsnNode n -> member(out, n.owner, n.name, n.desc);
                    case MethodInsnNode n -> {
                        member(out, n.owner, n.name, n.desc);
                        out.writeBoolean(n.itf);
                    }
                    case InvokeDynamicInsnNode n -> {
                        out.writeUTF(n.name);
                        out.writeUTF(n.desc);
                        constant(out, n.bsm);
                        out.writeInt(n.bsmArgs.length);
                        for (Object arg : n.bsmArgs) constant(out, arg);
                    }
                    case LdcInsnNode n -> constant(out, n.cst);
                    case IincInsnNode n -> { out.writeInt(n.var); out.writeInt(n.incr); }
                    case JumpInsnNode n -> {
                        if (opcode == Opcodes.JSR) throw new IllegalArgumentException("JSR");
                        if (opcode != Opcodes.GOTO) {
                            boolean cut = cuts.contains(i * 2);
                            remaining -= cut ? 1 : 0;
                            out.writeInt(cut ? -1 : id(insn.getNext(), order, ids));
                            cut = cuts.contains(i * 2 + 1);
                            remaining -= cut ? 1 : 0;
                            out.writeInt(cut ? -1 : id(n.label, order, ids));
                            if (cuts.contains(i * 2) && cut) throw new IllegalArgumentException("Both edges omitted");
                        } else out.writeInt(id(n.label, order, ids));
                    }
                    case MultiANewArrayInsnNode n -> { out.writeUTF(n.desc); out.writeInt(n.dims); }
                    case TableSwitchInsnNode n -> {
                        out.writeInt(n.min);
                        out.writeInt(n.max);
                        out.writeInt(id(n.dflt, order, ids));
                        for (var label : n.labels) out.writeInt(id(label, order, ids));
                    }
                    case LookupSwitchInsnNode n -> {
                        out.writeInt(n.keys.size());
                        out.writeInt(id(n.dflt, order, ids));
                        for (int j = 0; j < n.keys.size(); j++) {
                            out.writeInt(n.keys.get(j));
                            out.writeInt(id(n.labels.get(j), order, ids));
                        }
                    }
                    default -> throw new IllegalArgumentException("Unsupported instruction: " + insn.getType());
                }
                if (opcode == Opcodes.RET) throw new IllegalArgumentException("RET");
                if (!(insn instanceof JumpInsnNode || insn instanceof TableSwitchInsnNode || insn instanceof LookupSwitchInsnNode)
                        && !(opcode >= Opcodes.IRETURN && opcode <= Opcodes.RETURN) && opcode != Opcodes.ATHROW) {
                    out.writeInt(id(insn.getNext(), order, ids));
                }
                // Protect against injections through an exception handler as well as normal jumps.
                // Encode the ordered handlers of this instruction, not file offsets or dead ranges.
                int index = method.instructions.indexOf(insn);
                for (var handler : method.tryCatchBlocks) {
                    if (index >= method.instructions.indexOf(handler.start) && index < method.instructions.indexOf(handler.end)) {
                        out.writeInt(id(handler.handler, order, ids));
                        out.writeUTF(handler.type == null ? "" : handler.type);
                    }
                }
                out.writeInt(-1);
            }
        }
        if (remaining != 0) throw new IllegalArgumentException("Missing cut edge");
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static int id(AbstractInsnNode insn, ArrayList<AbstractInsnNode> order, Map<AbstractInsnNode, Integer> ids) {
        while (insn != null && insn.getOpcode() < 0) insn = insn.getNext();
        if (insn == null) throw new IllegalArgumentException("Missing instruction");
        var old = ids.get(insn);
        if (old != null) return old;
        int next = order.size();
        ids.put(insn, next);
        order.add(insn);
        return next;
    }

    private static void member(DataOutputStream out, String owner, String name, String descriptor) throws IOException {
        out.writeUTF(owner);
        out.writeUTF(name);
        out.writeUTF(descriptor);
    }

    private static void constant(DataOutputStream out, Object value) throws IOException {
        switch (value) {
            case Integer n -> { out.writeByte(0); out.writeInt(n); }
            case Long n -> { out.writeByte(1); out.writeLong(n); }
            case Float n -> { out.writeByte(2); out.writeInt(Float.floatToRawIntBits(n)); }
            case Double n -> { out.writeByte(3); out.writeLong(Double.doubleToRawLongBits(n)); }
            case String s -> { out.writeByte(4); out.writeUTF(s); }
            case Type t -> { out.writeByte(5); out.writeUTF(t.getDescriptor()); }
            case Handle h -> {
                out.writeByte(6);
                out.writeInt(h.getTag());
                member(out, h.getOwner(), h.getName(), h.getDesc());
                out.writeBoolean(h.isInterface());
            }
            case ConstantDynamic d -> {
                out.writeByte(7);
                out.writeUTF(d.getName());
                out.writeUTF(d.getDescriptor());
                constant(out, d.getBootstrapMethod());
                out.writeInt(d.getBootstrapMethodArgumentCount());
                for (int i = 0; i < d.getBootstrapMethodArgumentCount(); i++) constant(out, d.getBootstrapMethodArgument(i));
            }
            default -> throw new IllegalArgumentException("Unsupported constant");
        }
    }

    private LootGuardCode() {}
}
