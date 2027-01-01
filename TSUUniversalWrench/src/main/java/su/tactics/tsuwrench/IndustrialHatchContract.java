package su.tactics.tsuwrench;

import static org.objectweb.asm.Opcodes.*;
import static su.tactics.tsuwrench.IndustrialMachineContract.*;
import static su.tactics.tsuwrench.MachineBytecode.*;
import static su.tactics.tsuwrench.MachinePlatformContract.*;

import java.io.IOException;
import java.util.Set;

/** Contract for HatchReferences: on successful rematch only three controller types replace old refs. */
final class IndustrialHatchContract {
    private static final String CBS = MACH + "blockentities/multiblocks/";
    private static final String CRAFT = CBS + "AbstractCraftingMultiblockBlockEntity";
    private static final String ELECTRIC = CBS + "AbstractElectricCraftingMultiblockBlockEntity";
    private static final String GENERATOR = CBS + "GeneratorMultiblockBlockEntity";
    private static final String INV = COMP + "MultiblockInventoryComponent";
    private static final String LIST = "Ljava/util/List;";
    private static final String CASE = "(" + obj(MATCHER) + ")V";
    private static final String APPEND = "(" + LIST + ")V";

    static void verify(MachineBytecode mi) throws IOException {
        var controller = mi.type(CONTROLLER);
        var matcher = mi.type(MATCHER);
        var hatch = mi.type(HATCH);
        need(MBE.equals(controller.superName) && MBE.equals(hatch.superName), "MI controller/hatch hierarchy");
        var link = injected(controller, "link", "()V", ACC_PROTECTED | ACC_FINAL, NOT_INSTANCE_CODE);
        var callback = call(INVOKEVIRTUAL, CONTROLLER, "onRematch", CASE);
        var rematch = call(INVOKEVIRTUAL, MATCHER, "rematch", "(" + obj(LEVEL) + ")V");
        int nativeMatch = link.once(rematch, "native rematch");
        int wrapped = link.once(callback, "hatch reference observation wrap operation");
        link.check(wrapped == nativeMatch + 4 && link.matches(nativeMatch + 1, var(ALOAD, 0), var(ALOAD, 0),
                        member(GETFIELD, CONTROLLER, "shapeMatcher", obj(MATCHER)), callback),
                "observe the same matcher immediately after the native rematch");
        link.requireOnReturn(nativeMatch, wrapped, "rematch must record live references before returning");
        code(matcher, "getMatchedHatches", "()" + LIST, ACC_PUBLIC, NOT_INSTANCE_CODE).exact("return the actual matched hatch list",
                var(ALOAD, 0), member(GETFIELD, MATCHER, "matchedHatches", LIST),
                call(INVOKESTATIC, "java/util/Collections", "unmodifiableList", "(" + LIST + ")" + LIST), op(ARETURN));
        var successful = code(matcher, "isMatchSuccessful", "()Z", ACC_PUBLIC, NOT_INSTANCE_CODE);
        successful.exact("only a fresh successful match releases former references", var(ALOAD, 0),
                member(GETFIELD, MATCHER, "matchSuccessful", "Z"), op(IFEQ), var(ALOAD, 0),
                member(GETFIELD, MATCHER, "needsRematch", "Z"), op(IFNE), op(ICONST_1), op(GOTO), op(ICONST_0), op(IRETURN));
        successful.check(successful.target(2) == 8 && successful.target(5) == 8 && successful.target(7) == 9,
                "return true only for the current matched shape");
        var match = code(matcher, "rematch", "(" + obj(LEVEL) + ")V", ACC_PUBLIC, NOT_INSTANCE_CODE);
        match.order("release former hatches before linking current matches", call(INVOKEVIRTUAL, MATCHER, "unlinkHatches", "()V"),
                member(GETFIELD, MATCHER, "matchedHatches", LIST), call(INVOKEVIRTUAL, HATCH, "link", "(" + obj(MACH + "models/MachineCasing") + ")V"));

        String casing = obj(MC + "resources/ResourceLocation");
        var matched = code(hatch, "isMatched", "()Z", ACC_PUBLIC, NOT_INSTANCE_CODE);
        matched.exact("a hatch with a live match must be busy", var(ALOAD, 0), member(GETFIELD, HATCH, "matchedCasing", casing),
                op(IFNULL), op(ICONST_1), op(GOTO), op(ICONST_0), op(IRETURN));
        matched.check(matched.target(2) == 5 && matched.target(4) == 6, "matched casing must yield true");
        var stack = mi.type(MI + "inventory/AbstractConfigurableStack");
        code(stack, "toNbt", "(" + obj(PROVIDER) + ")" + obj(NBT), ACC_PUBLIC, NOT_INSTANCE_CODE)
                .key(NBT, "machineLocked", "putBoolean", "(Ljava/lang/String;Z)V");
        code(stack, "<init>", NBT_IO, ACC_PUBLIC, NOT_INSTANCE_CODE).key(NBT, "machineLocked", "getBoolean", "(Ljava/lang/String;)Z");

        for (String simple : Set.of("ElectricBlastFurnaceBlockEntity", "ElectricCraftingMultiblockBlockEntity")) {
            var type = mi.type(CBS + simple);
            need(ELECTRIC.equals(type.superName) && find(type, "onRematch", CASE) == null,
                    simple + " must inherit the audited rematch implementation");
        }
        var electric = mi.type(ELECTRIC);
        var crafting = mi.type(CRAFT);
        var generator = mi.type(GENERATOR);
        need(CRAFT.equals(electric.superName) && CONTROLLER.equals(crafting.superName)
                        && CONTROLLER.equals(generator.superName), "MI stock controller rematch hierarchy");
        var craft = code(crafting, "onRematch", CASE, ACC_PROTECTED, NOT_INSTANCE_CODE);
        var e = code(electric, "onRematch", CASE, ACC_PROTECTED, NOT_INSTANCE_CODE);
        var g = code(generator, "onRematch", CASE, ACC_PROTECTED, NOT_INSTANCE_CODE);
        var base = call(INVOKESPECIAL, CRAFT, "onRematch", CASE);
        int callBase = e.once(base, "inventory rebuild inherited from crafting controller");
        e.requireOnReturn(0, callBase, "electric controller must rebuild inventory before returning");
        checkInventoryRebuild(craft);
        checkInventoryRebuild(g);
        checkEnergyRebuild(e, "Inputs");
        checkEnergyRebuild(g, "Outputs");

        var inventory = mi.type(INV);
        String rebuildList = "(" + LIST + LIST + "Ljava/util/function/BiConsumer;)V";
        var rebuild = code(inventory, "rebuild", CASE, ACC_PUBLIC, NOT_INSTANCE_CODE);
        rebuild.once(call(INVOKEVIRTUAL, MATCHER, "getMatchedHatches", "()" + LIST), "source of rebuilt slot references");
        var rebuildCall = call(INVOKEVIRTUAL, INV, "rebuildList", rebuildList);
        rebuild.check(rebuild.count(rebuildCall) == 4, "rematch must replace all four item/fluid lists");
        for (String list : Set.of("itemInputs", "itemOutputs", "fluidInputs", "fluidOutputs")) {
            int listRef = rebuild.once(member(GETFIELD, INV, list, LIST), list + " rebuild argument");
            rebuild.check(rebuild.matches(listRef + 1, op(INVOKEDYNAMIC), rebuildCall), "rebuild the expected list " + list);
            rebuild.requireOnReturn(0, listRef + 2, "returning without replacing " + list + " can release a busy hatch");
        }
        var rebuildSlots = code(inventory, "rebuildList", rebuildList, ACC_PRIVATE, NOT_INSTANCE_CODE);
        var append = call(INVOKEINTERFACE, "java/util/function/BiConsumer", "accept", "(Ljava/lang/Object;Ljava/lang/Object;)V");
        int clear = rebuildSlots.once(call(INVOKEINTERFACE, "java/util/List", "clear", "()V"), "discard old slot list");
        rebuildSlots.check(clear > 0 && rebuildSlots.matches(clear - 1, var(ALOAD, 2)) &&
                        rebuildSlots.once(append, "attach slots from current hatches") > clear, "clear the same list that receives new slot references");
        rebuildSlots.requireOnReturn(0, clear, "slot lists must be empty before rebuilding");
    }

    private static int successPath(Code code) throws IOException {
        int condition = code.once(call(INVOKEVIRTUAL, MATCHER, "isMatchSuccessful", "()Z"), "successful-rematch guard");
        code.check(code.matches(condition + 1, op(IFEQ)), "test successful rematch before replacing references");
        return condition + 2;
    }

    private static void checkInventoryRebuild(Code code) throws IOException {
        int start = successPath(code);
        int rebuild = code.once(call(INVOKEVIRTUAL, INV, "rebuild", CASE), "rebuild inventory references");
        code.check(rebuild >= start && code.matches(rebuild - 3, var(ALOAD, 0),
                        i -> i instanceof org.objectweb.asm.tree.FieldInsnNode f && f.getOpcode() == GETFIELD
                                && f.name.equals("inventory") && f.desc.equals(obj(INV)), var(ALOAD, 1)),
                "rebuild the controller's inventory from this matcher");
        code.requireOnReturn(start, rebuild, "success must replace old inventory references");
    }

    private static void checkEnergyRebuild(Code code, String direction) throws IOException {
        int start = successPath(code);
        String owner = direction.equals("Inputs") ? ELECTRIC : GENERATOR;
        String field = "energy" + direction;
        var target = member(GETFIELD, owner, field, LIST);
        var clear = call(INVOKEINTERFACE, "java/util/List", "clear", "()V");
        var append = call(INVOKEVIRTUAL, HATCH, "appendEnergy" + direction, APPEND);
        int clearAt = code.once(clear, "discard the previous energy references");
        int appendAt = code.once(append, "add matched hatch references");
        code.check(clearAt > start && clearAt < appendAt && code.matches(clearAt - 2, var(ALOAD, 0), target, clear)
                        && code.matches(appendAt - 2, var(ALOAD, 0), target, append),
                "clear and rebuild the same energy list on a successful rematch");
        code.requireOnReturn(start, clearAt, "success must replace old energy refs");
        code.order("use matched hatches to rebuild energy references", clear, call(INVOKEVIRTUAL, MATCHER, "getMatchedHatches", "()" + LIST), append);
    }

    private IndustrialHatchContract() {}
}
