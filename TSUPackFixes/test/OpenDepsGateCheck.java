package su.tactics.tsufixes.mixin;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipFile;
import net.neoforged.neoforgespi.language.MavenVersionAdapter;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Real EXMI/PNC bytecode and counterexamples, without loading either mod. */
public final class OpenDepsGateCheck {
    private static final String RECIPES = "com/kneelawk/exmi/pneumaticcraft/recipe/";
    private static final String HEAT = "me/desht/pneumaticcraft/common/heat/HeatUtil";
    private static final String LEGACY = "(Ljava/lang/String;)Lnet/minecraft/network/chat/Component;";
    private static final String CURRENT = "(Ljava/lang/String;)Lnet/minecraft/network/chat/MutableComponent;";

    public static void main(String[] args) throws Exception {
        try (ZipFile exmi = new ZipFile(Path.of(args[0]).toFile()); ZipFile pnc = new ZipFile(Path.of(args[1]).toFile())) {
            ClassNode recipe = read(exmi, RECIPES + "AbstractPNCEmiRecipe");
            ClassNode refinery = read(exmi, RECIPES + "RefineryEmiRecipe");
            ClassNode heat = read(pnc, HEAT);
            check(FixesMixinPlugin.brokenTemperatureGauge(recipe, heat), "legacy temperature call with .51 PNC");
            check(FixesMixinPlugin.brokenRefinery(refinery), "both empty refinery results with .51 EXMI");

            var bridge = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "formatHeatString", LEGACY, null, null);
            heat.methods.add(bridge);
            check(!FixesMixinPlugin.brokenTemperatureGauge(recipe, heat), "PNC still has legacy API");
            heat.methods.remove(bridge);
            var call = recipe.methods.stream().filter(m -> m.name.equals("addTemperatureGauge"))
                    .flatMap(m -> Arrays.stream(m.instructions.toArray()))
                    .filter(i -> i instanceof MethodInsnNode c && c.owner.equals(HEAT) && c.desc.equals(LEGACY))
                    .map(MethodInsnNode.class::cast).findFirst().orElseThrow();
            call.desc = CURRENT;
            check(!FixesMixinPlugin.brokenTemperatureGauge(recipe, heat), "EXMI already uses the new API");

            ClassNode missingField = read(exmi, RECIPES + "RefineryEmiRecipe");
            missingField.fields.removeIf(f -> f.name.equals("input"));
            check(!FixesMixinPlugin.brokenRefinery(missingField), "required shadow field absent");
            var outputs = refinery.methods.stream().filter(m -> m.name.equals("getOutputs")).findFirst().orElseThrow();
            outputs.instructions.clear();
            outputs.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
            outputs.instructions.add(new FieldInsnNode(Opcodes.GETFIELD, refinery.name, "outputs", "Ljava/util/List;"));
            outputs.instructions.add(new InsnNode(Opcodes.ARETURN));
            check(!FixesMixinPlugin.brokenRefinery(refinery), "EXMI already returns actual outputs");
        }
        copycats(args[4], args[5]);
        range("1.21.1", "1.21", "1.21.2");
        var neo = MavenVersionAdapter.createFromVersionSpec(args[3]);
        for (int patch : new int[]{248,249,262,269,300}) {
            check(neo.containsVersion(new DefaultArtifactVersion("21.1."+patch)) == (patch >= 249), "NeoForge " + patch);
        }
        var nc = MavenVersionAdapter.createFromVersionSpec(args[2]);
        var standaloneIfFix = MavenVersionAdapter.createFromVersionSpec("*");
        check(standaloneIfFix.containsVersion(new DefaultArtifactVersion("1.0.1")), "standalone IF Curse Fix is incompatible");
        check(!nc.containsVersion(new DefaultArtifactVersion("1.3.5")), "NC minimum");
        for (int patch = 6; patch <= 16; ++patch) {
            var version = new DefaultArtifactVersion("1.3." + patch);
            check(nc.containsVersion(version), "NC required lower bound: " + version);
        }
        range("1.0.22", "1.0.21", "1.0.26");
        range("2101.1.24", "2101.1.23", "2101.1.25");
        range("1.21-3.6.39", "1.21-3.6.38", "1.21-3.6.40");
        System.out.println("PASS: EXMI gates (2 original, 4 counterexamples), Maven ranges incl. NeoForge and NC");
    }

    private static void copycats(String ccPath, String emiPath) throws Exception {
        try (ZipFile cc = new ZipFile(ccPath); ZipFile emi = new ZipFile(emiPath)) {
            var plugin = read(cc, "com/copycatsplus/copycats/compat/recipe_viewers/CopycatsEMI");
            var tabs = read(cc, "com/copycatsplus/copycats/CCCreativeTabs");
            var toggles = read(cc, "com/copycatsplus/copycats/config/FeatureToggle");
            var api = read(emi, "dev/emi/emi/api/EmiPlugin");
            var registry = read(emi, "dev/emi/emi/registry/EmiRegistryImpl");
            var reload = read(emi, "dev/emi/emi/runtime/EmiReloadManager");
            java.util.function.BooleanSupplier gate = () -> FixesMixinPlugin.brokenCopycats(plugin, tabs, toggles, api, registry, reload);
            check(gate.getAsBoolean(), "original Copycats/EMI");
            var init = api.methods.stream().filter(m -> m.name.equals("initialize")).findFirst().orElseThrow();
            plugin.methods.add(init);
            check(!gate.getAsBoolean(), "upstream already initializes");
            plugin.methods.remove(init);
            for (var node : new ClassNode[]{plugin, registry, reload, toggles}) {
                String name = node == plugin ? "refreshItemList" : node == registry ? "removeEmiStacks" : node == reload ? "reload" : "isEnabled";
                var method = node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
                method.name = "changed";
                check(!gate.getAsBoolean(), "missing " + name);
                method.name = name;
            }
            check(gate.getAsBoolean(), "restored inputs");
            var refresh = plugin.methods.stream().filter(m -> m.name.equals("refreshItemList")).findFirst().orElseThrow();
            refresh.instructions.insert(new InsnNode(Opcodes.RETURN));
            check(!gate.getAsBoolean(), "early return despite retained method references");
            refresh.instructions.remove(refresh.instructions.getFirst());
            tabs.fields.removeIf(f -> f.name.equals("FUNCTIONAL"));
            check(!gate.getAsBoolean(), "missing group");
            System.out.println("PASS: Copycats + EMI gate, real bytecode and 7 counterexamples");
        }
    }

    private static ClassNode read(ZipFile jar, String name) throws Exception {
        ClassNode node = new ClassNode();
        try (var in = jar.getInputStream(jar.getEntry(name + ".class"))) {
            new ClassReader(in).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        return node;
    }

    private static void range(String min, String older, String newer) throws Exception {
        var range = MavenVersionAdapter.createFromVersionSpec("[" + min + ",)");
        check(!range.containsVersion(new DefaultArtifactVersion(older)), "range must reject " + older);
        check(range.containsVersion(new DefaultArtifactVersion(min)), "range must accept " + min);
        check(range.containsVersion(new DefaultArtifactVersion(newer)), "range must accept " + newer);
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
