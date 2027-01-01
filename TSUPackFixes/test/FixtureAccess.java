package su.tactics.tsufixes.nc;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;

/** Apply the single pinned Mek AT needed by the registry fixture (the ModDev jar has no mod ATs). */
public final class FixtureAccess {
    public static void premain(String args, Instrumentation inst) {
        inst.addTransformer(new ClassFileTransformer() {
            @Override public byte[] transform(ClassLoader loader, String name, Class<?> type,
                                               ProtectionDomain domain, byte[] bytes) {
                if (!"net/minecraft/world/level/block/state/BlockBehaviour$Properties".equals(name)) return null;
                var node = new ClassNode();
                new ClassReader(bytes).accept(node, 0);
                var field = node.fields.stream().filter(f -> f.name.equals("lightEmission")
                        && f.desc.equals("Ljava/util/function/ToIntFunction;")).findFirst().orElseThrow();
                field.access = (field.access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED)) | Opcodes.ACC_PUBLIC;
                var writer = new ClassWriter(0);
                node.accept(writer);
                return writer.toByteArray();
            }
        });
    }

    private FixtureAccess() {}
}
