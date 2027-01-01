package su.tactics.tsufixes.mixin;

import java.io.IOException;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.fml.loading.moddiscovery.ModFileInfo;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Inspect discovery metadata and original class bytes, never load an optional mod's classes. */
public final class FixesMixinPlugin implements IMixinConfigPlugin {
    private static final String ROOT = "su.tactics.tsufixes.mixin.";
    private static final String STOCK_BACKTANK = "be7c4cc340c861ae3477c7af65a9bd3dacff8b0bf94547a9487117fa0165c434";
    private static final String STOCK_SLEEP_HANDLER = "ade7b06e6c5efb4ca015cb8b000906c861cb5bc115f7aa201840849867939fd7";
    private static final String HEAT_UTIL = "me/desht/pneumaticcraft/common/heat/HeatUtil";
    private static final String LEGACY_HEAT = "(Ljava/lang/String;)Lnet/minecraft/network/chat/Component;";
    private static final String CURRENT_HEAT = "(Ljava/lang/String;)Lnet/minecraft/network/chat/MutableComponent;";
    private static final String LIST = "()Ljava/util/List;";

    @Override
    public boolean shouldApplyMixin(String target, String mixin) {
        LoadingModList mods = LoadingModList.get();
        if (mods == null) return false;
        return switch (mixin) {
            case ROOT + "creatingspace.OxygenBacktankMixin" -> matchesCreatingSpace(mods, target, STOCK_BACKTANK);
            case ROOT + "creatingspace.OverworldSleepMixin" -> matchesCreatingSpace(mods, target, STOCK_SLEEP_HANDLER);
            case ROOT + "exmi.AbstractPNCEmiRecipeMixin", ROOT + "exmi.RefineryEmiRecipeMixin" ->
                    matchesExmi(mods, target, mixin.endsWith(".AbstractPNCEmiRecipeMixin"));
            case ROOT + "copycats.CopycatsEmiMixin" -> matchesCopycats(mods, target);
            default -> false;
        };
    }

    private static boolean matchesCopycats(LoadingModList mods, String target) {
        if (FMLLoader.getDist() != Dist.CLIENT) return false;
        var cc = mods.getModFileById("copycats");
        var emi = mods.getModFileById("emi");
        if (cc == null || emi == null) return false;
        try {
            boolean match = brokenCopycats(inspect(bytes(cc, target)),
                    inspect(bytes(cc, "com/copycatsplus/copycats/CCCreativeTabs")),
                    inspect(bytes(cc, "com/copycatsplus/copycats/config/FeatureToggle")),
                    inspect(bytes(emi, "dev/emi/emi/api/EmiPlugin")),
                    inspect(bytes(emi, "dev/emi/emi/registry/EmiRegistryImpl")),
                    inspect(bytes(emi, "dev/emi/emi/runtime/EmiReloadManager")));
            if (!match) LoggerFactory.getLogger("TSU Pack Fixes").info("Skipping Copycats EMI fix: different bytecode");
            return match;
        } catch (IOException | RuntimeException ex) {
            LoggerFactory.getLogger("TSU Pack Fixes").warn("Skipping Copycats EMI fix: cannot verify {}", target, ex);
            return false;
        }
    }

    static boolean brokenCopycats(ClassNode cc, ClassNode tabs, ClassNode toggle, ClassNode plugin,
                                   ClassNode registry, ClassNode reload) {
        int pubStatic = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC;
        if (!cc.interfaces.contains(plugin.name) || cc.methods.stream().anyMatch(m -> m.name.equals("initialize"))
                || plugin.methods.stream().noneMatch(m -> m.name.equals("initialize") && m.desc.equals("(Ldev/emi/emi/api/EmiInitRegistry;)V")
                    && m.instructions.size() == 1 && m.instructions.getFirst().getOpcode() == Opcodes.RETURN)
                || !List.of("DECORATIVE", "FUNCTIONAL").stream().allMatch(name -> tabs.fields.stream().anyMatch(f ->
                    f.name.equals(name) && f.desc.equals("Ljava/util/List;") && (f.access & pubStatic) == pubStatic))
                || toggle.methods.stream().noneMatch(m -> m.name.equals("isEnabled") && m.desc.equals("(Lnet/minecraft/resources/ResourceLocation;)Z")
                    && (m.access & pubStatic) == pubStatic)
                || !List.of("reload()V", "isLoaded()Z").stream().allMatch(sig -> reload.methods.stream().anyMatch(m ->
                    (m.name + m.desc).equals(sig) && (m.access & pubStatic) == pubStatic))) return false;
        // Only a trivial registry cache, not a plugin that already handles registration.
        var register = cc.methods.stream().filter(m -> m.name.equals("register") && m.desc.equals("(Ldev/emi/emi/api/EmiRegistry;)V")
                && (m.access & Opcodes.ACC_STATIC) == 0).findFirst().orElse(null);
        var refresh = cc.methods.stream().filter(m -> m.name.equals("refreshItemList") && m.desc.equals("()V")
                && (m.access & pubStatic) == pubStatic).findFirst().orElse(null);
        if (register == null || refresh == null || register.instructions.size() != 3
                || !(register.instructions.get(1) instanceof FieldInsnNode store) || store.getOpcode() != Opcodes.PUTSTATIC
                || !store.owner.equals(cc.name) || !store.name.equals("REGISTRY")) return false;
        // Reject e.g. an upstream early return, a reload request, or a switch to filtered removals.
        int filters = 0, guards = 0;
        for (var insn : refresh.instructions) {
            if (insn.getOpcode() == Opcodes.IFNULL) guards++;
            else if (insn instanceof org.objectweb.asm.tree.JumpInsnNode || insn.getOpcode() == Opcodes.PUTSTATIC
                    || (insn.getOpcode() == Opcodes.RETURN && insn != refresh.instructions.getLast())) return false;
            if (insn instanceof MethodInsnNode call) {
                if (call.owner.equals("java/util/stream/Stream") && call.name.equals("filter")) filters++;
                else if (!call.owner.equals("java/util/stream/Stream") && !call.owner.equals("java/util/List")
                        && !call.owner.equals("java/util/Objects")) return false;
            }
        }
        if (guards != 1 || filters != 2) return false;
        var actions = Arrays.stream(refresh.instructions.toArray()).filter(InvokeDynamicInsnNode.class::isInstance)
                .flatMap(i -> Arrays.stream(((InvokeDynamicInsnNode)i).bsmArgs)).filter(Handle.class::isInstance)
                .map(Handle.class::cast).filter(h -> h.getOwner().equals("dev/emi/emi/api/EmiRegistry")
                        && h.getDesc().equals("(Ldev/emi/emi/api/stack/EmiStack;)V")).map(Handle::getName).toList();
        return actions.equals(List.of("removeEmiStacks", "removeEmiStacks", "addEmiStack", "addEmiStack"))
                && appendsTo(registry, "addEmiStack(Ldev/emi/emi/api/stack/EmiStack;)V", "stacks")
                && appendsTo(registry, "removeEmiStacks(Ljava/util/function/Predicate;)V", "invalidators");
    }

    private static boolean appendsTo(ClassNode registry, String signature, String list) {
        return registry.methods.stream().anyMatch(m -> (m.name + m.desc).equals(signature) && m.instructions.size() == 5
                && m.instructions.get(0) instanceof FieldInsnNode f && f.getOpcode() == Opcodes.GETSTATIC
                && f.owner.equals("dev/emi/emi/registry/EmiStackList") && f.name.equals(list)
                && m.instructions.get(2) instanceof MethodInsnNode call && call.owner.equals("java/util/List") && call.name.equals("add"));
    }

    private static boolean matchesCreatingSpace(LoadingModList mods, String target, String expectedHash) {
        ModFileInfo cs = mods.getModFileById("creatingspace");
        if (cs == null) return false;
        try {
            // A private fork can keep the upstream version despite an already patched method.
            return expectedHash.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes(cs, target))));
        } catch (IOException | RuntimeException ex) {
            LoggerFactory.getLogger("TSU Pack Fixes").warn("Skipping Creating Space fix: cannot verify {}", target, ex);
            return false;
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static boolean matchesExmi(LoadingModList mods, String target, boolean temperature) {
        if (FMLLoader.getDist() != Dist.CLIENT || mods.getModFileById("emi") == null) return false;
        ModFileInfo pnc = mods.getModFileById("pneumaticcraft");
        ModFileInfo exmi = mods.getModFileById("extra_mod_integrations_pneumaticcraft");
        if (pnc == null || exmi == null) return false;
        try {
            ClassNode recipe = inspect(bytes(exmi, target));
            return temperature ? brokenTemperatureGauge(recipe, inspect(bytes(pnc, HEAT_UTIL))) : brokenRefinery(recipe);
        } catch (IOException | RuntimeException ex) {
            LoggerFactory.getLogger("TSU Pack Fixes").warn("Skipping EXMI fix: cannot verify {}", target, ex);
            return false;
        }
    }

    private static byte[] bytes(ModFileInfo mod, String target) throws IOException {
        return Files.readAllBytes(mod.getFile().findResource(target.replace('.', '/') + ".class"));
    }

    private static ClassNode inspect(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return node;
    }

    static boolean brokenTemperatureGauge(ClassNode recipe, ClassNode heatUtil) {
        if (!HEAT_UTIL.equals(heatUtil.name)
                || heatUtil.methods.stream().anyMatch(m -> m.name.equals("formatHeatString") && m.desc.equals(LEGACY_HEAT))
                || heatUtil.methods.stream().noneMatch(m -> m.name.equals("formatHeatString") && m.desc.equals(CURRENT_HEAT)
                        && (m.access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC)) == (Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC))) {
            return false;
        }
        return recipe.methods.stream().filter(m -> m.name.equals("addTemperatureGauge") && (m.access & Opcodes.ACC_STATIC) != 0)
                .anyMatch(m -> java.util.Arrays.stream(m.instructions.toArray()).anyMatch(insn ->
                        insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESTATIC
                                && call.owner.equals(HEAT_UTIL) && call.name.equals("formatHeatString") && call.desc.equals(LEGACY_HEAT)));
    }

    static boolean brokenRefinery(ClassNode recipe) {
        return hasFinalField(recipe, "input", "Ldev/emi/emi/api/stack/EmiIngredient;")
                && hasFinalField(recipe, "outputs", "Ljava/util/List;")
                && returnsEmptyList(recipe, "getInputs") && returnsEmptyList(recipe, "getOutputs");
    }

    private static boolean hasFinalField(ClassNode owner, String name, String desc) {
        return owner.fields.stream().anyMatch(f -> f.name.equals(name) && f.desc.equals(desc)
                && (f.access & (Opcodes.ACC_FINAL | Opcodes.ACC_STATIC)) == Opcodes.ACC_FINAL);
    }

    private static boolean returnsEmptyList(ClassNode owner, String name) {
        return owner.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(LIST)
                && (m.access & Opcodes.ACC_STATIC) == 0 && m.tryCatchBlocks.isEmpty()).anyMatch(m -> {
            var code = java.util.Arrays.stream(m.instructions.toArray()).filter(i -> i.getOpcode() >= 0).toList();
            return code.size() == 2 && code.getFirst() instanceof MethodInsnNode call
                    && call.getOpcode() == Opcodes.INVOKESTATIC && call.owner.equals("java/util/List")
                    && call.name.equals("of") && call.desc.equals(LIST) && code.getLast().getOpcode() == Opcodes.ARETURN;
        });
    }

    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
