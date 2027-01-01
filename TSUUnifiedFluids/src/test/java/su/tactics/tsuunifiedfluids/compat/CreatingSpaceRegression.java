package su.tactics.tsuunifiedfluids.compat;

import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.FieldInsnNode;
import su.tactics.tsuunifiedfluids.config.RuleSet;

/** Byte-level regression on the real upstream class. No mod classes are loaded. */
public final class CreatingSpaceRegression {
    public static void main(String[] args) throws Exception {
        if (args.length < 1 || args.length > 2) throw new IllegalArgumentException("Expected stock.jar [patched.jar]");
        Path config = Files.createTempDirectory("uf-creating-space-");
        try (var stock = FileSystems.newFileSystem(Path.of(args[0]))) {
            Path source = stock.getPath(CreatingSpaceCompat.RESOURCE);
            Set<String> noMI = Set.of("create", "creatingspace", "mekanism");
            RuleSet both = RuleSet.load(config, noMI::contains);
            check(CreatingSpaceCompat.isActive(both), "stock class / no MI");
            check(!CreatingSpaceCompat.isActive(RuleSet.load(config, "creatingspace"::equals)), "no canon");
            check(!CreatingSpaceCompat.isActive(RuleSet.load(config, "mekanism"::equals)), "no CS");
            Path local = config.resolve(RuleSet.FILE_NAME);
            for (String fluid : Set.of("hydrogen", "oxygen")) {
                Files.writeString(local, "{\"disabled_rules\":[\"mekanism:" + fluid + "\"]}");
                check(CreatingSpaceCompat.isActive(RuleSet.load(config, noMI::contains)), "only one active CS source");
            }
            Files.writeString(local, "{\"disabled_rules\":[\"mekanism:oxygen\",\"mekanism:hydrogen\"]}");
            check(!CreatingSpaceCompat.isActive(RuleSet.load(config, id -> true)), "unrelated active rules");

            ClassNode target = read(source);
            check(CreatingSpaceCompat.widenFluidTypes(target), "stock was not transformed");
            byte[] result = write(target);
            // Independent oracle: ASM output of the original four-site FluidCompat.java patch on MU9ngpM5.
            check(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(result))
                    .equals("e300f860aadc4d66af37f999e3d36029cd86b1fc6c42bf92c99c68359eda6b42"), "class differs from four-site reference");
            check(!CreatingSpaceCompat.widenFluidTypes(target) && Arrays.equals(result, write(target)), "second patch");
            ClassNode otherBuild = read(source);
            otherBuild.sourceFile = "OtherBuild.java";
            check(CreatingSpaceCompat.widenFluidTypes(otherBuild), "unrelated change disabled patch");
            otherBuild.sourceFile = target.sourceFile;
            check(Arrays.equals(result, write(otherBuild)), "changed unrelated instructions");
            if (args.length == 2) {
                try (var fork = FileSystems.newFileSystem(Path.of(args[1]))) {
                    Path patched = fork.getPath(CreatingSpaceCompat.RESOURCE);
                    ClassNode alreadyFixed = read(patched);
                    check(!CreatingSpaceCompat.widenFluidTypes(alreadyFixed)
                            && Arrays.equals(result, write(alreadyFixed)), "fork changed");
                    check(Arrays.equals(result, Files.readAllBytes(patched)), "old fork reference bytes");
                }
            }
            // Lose one site after discovery (e.g. another transformer). Do not partially edit the other three.
            var changed = read(source);
            var init = changed.methods.stream().filter(m -> m.name.equals("registerFluidInteractions")).findFirst().orElseThrow();
            for (var insn : init.instructions) {
                if (insn instanceof FieldInsnNode f && f.name.equals("LIQUID_OXYGEN")) {
                    f.name = "LIQUID_METHANE";
                    break;
                }
            }
            rejectWithoutEdits(changed);
            var mixed = read(source);
            var method = mixed.methods.stream().filter(m -> m.name.equals("registerFluidInteractions")).findFirst().orElseThrow();
            var ops = Arrays.stream(method.instructions.toArray()).filter(i -> i.getOpcode() >= 0).toList();
            for (int i = 0; i < ops.size(); i++) {
                AbstractInsnNode insn = ops.get(i);
                if (insn instanceof FieldInsnNode f && f.name.equals("LIQUID_HYDROGEN")) {
                    var cast = (TypeInsnNode) ops.get(i + 2);
                    cast.desc = "net/minecraft/world/level/material/Fluid";
                    rejectWithoutEdits(mixed); // cast and call disagree
                    ((MethodInsnNode) ops.get(i + 3)).owner = cast.desc;
                    break;
                }
            }
            rejectWithoutEdits(mixed); // only one pair was widened
            System.out.println("Creating Space selection, four-site class comparison and atomic rejection checks passed");
        } finally {
            Files.deleteIfExists(config.resolve(RuleSet.FILE_NAME));
            Files.delete(config);
        }
    }

    private static void rejectWithoutEdits(ClassNode node) {
        byte[] before = write(node);
        try {
            CreatingSpaceCompat.widenFluidTypes(node);
        } catch (IllegalStateException expected) {
            check(Arrays.equals(before, write(node)), "partial edit before rejection");
            return;
        }
        throw new AssertionError("expected rejection");
    }

    private static ClassNode read(Path path) throws java.io.IOException {
        var node = new ClassNode();
        new ClassReader(Files.readAllBytes(path)).accept(node, 0);
        return node;
    }

    private static byte[] write(ClassNode node) {
        var writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
