package su.tactics.tsuunifiedfluids.compat;

import java.util.ArrayList;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.TypeInsnNode;
import su.tactics.tsuunifiedfluids.config.RuleSet;

/** Early Mixin plugin support: never load Create, Creating Space or Minecraft classes here. */
public final class CreatingSpaceCompat {
    public static final String TARGET = "com.rae.creatingspace.init.ingameobject.FluidInit";
    private static final String OWNER = TARGET.replace('.', '/');
    public static final String RESOURCE = OWNER + ".class";
    private static final String ENTRY = "com/tterrag/registrate/util/entry/FluidEntry";
    private static final String VIRTUAL = "com/simibubi/create/content/fluids/VirtualFluid";
    private static final String FLUID = "net/minecraft/world/level/material/Fluid";

    private CreatingSpaceCompat() {}

    public static boolean isActive(RuleSet rules) {
        return rules.isMerged("creatingspace:liquid_oxygen") || rules.isMerged("creatingspace:liquid_hydrogen");
    }

    private record Site(TypeInsnNode cast, MethodInsnNode call) {}

    /** Validate the live method, not the distribution/version. A fully widened fork needs no edits. */
    public static boolean widenFluidTypes(ClassNode target) {
        if (!OWNER.equals(target.name)) throw unexpected("wrong target: " + target.name);
        var methods = target.methods.stream().filter(m -> m.name.equals("registerFluidInteractions")
                && m.desc.equals("()V") && (m.access & Opcodes.ACC_STATIC) != 0).toList();
        if (methods.size() != 1) throw unexpected("missing or ambiguous initializer");
        var sites = new ArrayList<Site>(4);
        int hydrogen = 0;
        for (var insn : methods.getFirst().instructions) {
            if (!(insn instanceof FieldInsnNode field) || !field.owner.equals(OWNER)
                    || !(field.name.equals("LIQUID_OXYGEN") || field.name.equals("LIQUID_HYDROGEN"))) continue;
            if (field.getOpcode() != Opcodes.GETSTATIC || !field.desc.equals("L" + ENTRY + ";")
                    || !(nextOp(field) instanceof MethodInsnNode get) || !virtualCall(get, ENTRY, "get", "()Ljava/lang/Object;")
                    || !(nextOp(get) instanceof TypeInsnNode cast) || cast.getOpcode() != Opcodes.CHECKCAST || !(cast.desc.equals(VIRTUAL) || cast.desc.equals(FLUID))
                    || !(nextOp(cast) instanceof MethodInsnNode call)
                    || !virtualCall(call, cast.desc, "getFluidType", "()Lnet/neoforged/neoforge/fluids/FluidType;")) {
                throw unexpected("changed instruction sequence for " + field.name);
            }
            sites.add(new Site(cast, call));
            if (field.name.equals("LIQUID_HYDROGEN")) hydrogen++;
        }
        if (sites.size() != 4 || hydrogen != 2) throw unexpected("expected two sites per fluid");
        long widened = sites.stream().filter(s -> s.cast.desc.equals(FLUID)).count();
        if (widened == sites.size()) return false;
        if (widened != 0) throw unexpected("partially widened initializer");
        for (Site site : sites) {
            site.cast.desc = FLUID;
            site.call.owner = FLUID;
        }
        return true;
    }

    private static boolean virtualCall(MethodInsnNode m, String owner, String name, String desc) {
        return m.getOpcode() == Opcodes.INVOKEVIRTUAL && !m.itf && m.owner.equals(owner)
                && m.name.equals(name) && m.desc.equals(desc);
    }

    private static AbstractInsnNode nextOp(AbstractInsnNode i) {
        do { i = i.getNext(); } while (i != null && i.getOpcode() < 0);
        return i;
    }

    private static IllegalStateException unexpected(String reason) {
        return new IllegalStateException("TSUUnifiedFluids: unexpected Creating Space FluidInit.registerFluidInteractions: " + reason);
    }
}
