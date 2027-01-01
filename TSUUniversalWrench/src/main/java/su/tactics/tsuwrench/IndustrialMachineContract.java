package su.tactics.tsuwrench;

import static org.objectweb.asm.Opcodes.*;
import static su.tactics.tsuwrench.MachineBytecode.*;
import static su.tactics.tsuwrench.MachinePlatformContract.*;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import org.objectweb.asm.Handle;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;

final class IndustrialMachineContract {
    static final String MI = "aztech/modern_industrialization/";
    static final String MACH = MI + "machines/";
    static final String MBE = MACH + "MachineBlockEntity";
    static final String MACHINE = MACH + "MachineBlock";
    static final String FAST_BE = MI + "blocks/FastBlockEntity";
    static final String COMP = MACH + "components/";
    static final String ORIENTATION = COMP + "OrientationComponent";
    static final String PLACER = COMP + "PlacedByComponent";
    static final String HATCH = MACH + "multiblocks/HatchBlockEntity";
    static final String CONTROLLER = MACH + "multiblocks/MultiblockMachineBlockEntity";
    static final String MATCHER = MACH + "multiblocks/ShapeMatcher";
    private static final String MCMP = MACH + "MachineComponent";
    private static final String MPOSE = "(" + obj(POS) + obj(STATE) + ")" + obj(MBE);
    private static final String READ_NBT = "(" + obj(NBT) + obj(PROVIDER) + "Z)V";
    private static final String INV = MI + "inventory/MIInventory";
    private static final String WRENCHABLE = MI + "blocks/WrenchableBlockEntity";
    private static final String LIST = "Ljava/util/List;";
    private static final String SOLAR = "net/swedz/extended_industrialization/machines/blockentity/SolarPanelMachineBlockEntity";
    private static final String GET_INT = "(Ljava/lang/String;)I";
    private static final String GET_LONG = "(Ljava/lang/String;)J";
    private static final String PUT_INT = "(Ljava/lang/String;I)V";
    private static final String PUT_LONG = "(Ljava/lang/String;J)V";

    static void verifyCore(MachineBytecode mi, MachineBytecode platform) throws IOException {
        industrialPlacement(platform);
        var block = mi.type(MACHINE);
        var entity = mi.type(MBE);
        need((block.access & ACC_PUBLIC) != 0 && (entity.access & ACC_PUBLIC) != 0 && BLOCK.equals(block.superName)
                        && FAST_BE.equals(entity.superName) && BE.equals(mi.type(FAST_BE).superName), "MI machine hierarchy");
        field(entity, "orientation", obj(ORIENTATION), ACC_PUBLIC, ACC_STATIC);
        code(block, "newBlockEntity", MPOSE, ACC_PUBLIC, NOT_INSTANCE_CODE).exact("worldless trial uses the native BE factory",
                var(ALOAD, 0), member(GETFIELD, MACHINE, "blockEntityConstructor", "Ljava/util/function/BiFunction;"), var(ALOAD, 1),
                var(ALOAD, 2), call(INVOKEINTERFACE, "java/util/function/BiFunction", "apply", "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"),
                typeInsn(CHECKCAST, MBE), op(ARETURN));
        var placed = injected(block, "setPlacedBy", SET_PLACED, ACC_PUBLIC, NOT_INSTANCE_CODE);
        placed.exact("invoke onPlaced once for the just-decoded BE", var(ALOAD, 1), var(ALOAD, 2),
                call(INVOKEVIRTUAL, LEVEL, "getBlockEntity", LOOKUP_BE), var(ASTORE, 6), var(ALOAD, 6), typeInsn(CHECKCAST, MBE),
                var(ALOAD, 4), var(ALOAD, 5), call(INVOKEVIRTUAL, MBE, "onPlaced", ON_PLACED), op(RETURN));
        var remove = injected(block, "onRemove", ON_REMOVE, ACC_PROTECTED, NOT_INSTANCE_CODE);
        drops(remove);
        wrenchListener(mi);
        machinePayload(mi, entity);
        placedBase(mi, entity);
        IndustrialHatchContract.verify(mi);
        verifyMachines("modern_industrialization", mi, mi);
        var hammer = mi.type(MI + "blocks/forgehammer/ForgeHammerBlock");
        need(BLOCK.equals(hammer.superName) && hammer.methods.stream().noneMatch(m -> Set.of("onRemove", "onPlace",
                        "onDestroyedByPlayer", "playerDestroy", "playerWillDestroy", "setPlacedBy", "createBlockStateDefinition").contains(m.name)),
                "the forge hammer must remain a passive block when removed or placed");
    }

    private static void drops(Code remove) throws IOException {
        var lookup = call(INVOKEVIRTUAL, LEVEL, "getBlockEntity", LOOKUP_BE);
        remove.once(lookup, "wrapped BE lookup");
        int join = remove.target(11);
        // Null substituted by the wrap must skip the whole spill branch, but still run super.
        remove.check(remove.method.tryCatchBlocks.isEmpty() && join > 12 && remove.target(4) == join &&
                        remove.matches(0, var(ALOAD, 1), var(ALOAD, 4), call(INVOKEVIRTUAL, STATE, "getBlock", "()" + obj(BLOCK)),
                                call(INVOKEVIRTUAL, STATE, "is", "(" + obj(BLOCK) + ")Z"), op(IFNE), var(ALOAD, 2), var(ALOAD, 3), lookup,
                                var(ASTORE, 6), var(ALOAD, 6), typeInsn(INSTANCEOF, MBE), op(IFEQ)) &&
                        remove.matches(join, var(ALOAD, 0), var(ALOAD, 1), var(ALOAD, 2), var(ALOAD, 3), var(ALOAD, 4), var(ILOAD, 5),
                                call(INVOKESPECIAL, BLOCK, "onRemove", ON_REMOVE), op(RETURN)) && join + 8 == remove.insns.size(),
                "drop guard no longer isolates the target BE contents from native removal");
        var stack = MI + "inventory/ConfigurableItemStack";
        var transfer = MI + "thirdparty/fabrictransfer/api/";
        var scatter = call(INVOKESTATIC, MC + "world/Containers", "dropItemStack", "(" + obj(LEVEL) + "DDD" + obj(STACK) + ")V");
        var extra = call(INVOKEVIRTUAL, MBE, "dropExtra", "()" + LIST);
        var inventory = call(INVOKEVIRTUAL, MBE, "getInventory", "()" + obj(INV));
        var zero = call(INVOKEVIRTUAL, stack, "setAmount", "(J)V");
        var ordinarySpill = scatter.or(extra).or(inventory).or(zero)
                .or(call(INVOKEVIRTUAL, INV, "getItemStacks", "()" + LIST))
                .or(call(INVOKEINTERFACE, "java/util/List", "iterator", "()Ljava/util/Iterator;"))
                .or(call(INVOKEINTERFACE, "java/util/Iterator", "hasNext", "()Z"))
                .or(call(INVOKEINTERFACE, "java/util/Iterator", "next", "()Ljava/lang/Object;"))
                .or(call(INVOKEVIRTUAL, POS, "getX", "()I")).or(call(INVOKEVIRTUAL, POS, "getY", "()I"))
                .or(call(INVOKEVIRTUAL, POS, "getZ", "()I"))
                .or(call(INVOKEVIRTUAL, stack, "getResource", "()" + obj(transfer + "storage/TransferVariant")))
                .or(call(INVOKEVIRTUAL, stack, "getAmount", "()J"))
                .or(call(INVOKEINTERFACE, transfer + "item/ItemVariant", "toStack", "(I)" + obj(STACK)));
        for (int n = 12; n < join; n++) {
            var i = remove.insns.get(n);
            remove.check(!(i instanceof MethodInsnNode) || ordinarySpill.test(i), "unrecognized effect inside suppressed drop branch");
            remove.check(i.getOpcode() != INVOKEDYNAMIC && i.getOpcode() != PUTFIELD && i.getOpcode() != PUTSTATIC,
                    "unrecognized state mutation inside suppressed drop branch");
        }
        remove.check(remove.count(scatter) == 2 && remove.count(extra) == 1 && remove.count(inventory) == 1 && remove.count(zero) == 1,
                "contents and extra drops must be handled entirely by the guarded branch");
    }

    private static void wrenchListener(MachineBytecode mi) throws IOException {
        var main = mi.type(MI + "MI");
        String event = NEO + "event/entity/player/PlayerInteractEvent$RightClickBlock";
        String listener = "lambda$new$3";
        String desc = "(" + obj(event) + ")V";
        String wrDesc = "(" + obj(PLAYER) + obj(MC + "world/InteractionHand") + obj(MC + "world/phys/BlockHitResult") + ")Z";
        var wrench = mi.type(WRENCHABLE);
        need((wrench.access & (ACC_PUBLIC | ACC_INTERFACE)) == (ACC_PUBLIC | ACC_INTERFACE), "MI WrenchableBlockEntity interface");
        method(wrench, "useWrench", wrDesc, ACC_PUBLIC, ACC_STATIC);
        var body = injected(main, listener, desc, ACC_STATIC, NON_CODE);
        int use = body.once(call(INVOKEINTERFACE, WRENCHABLE, "useWrench", wrDesc), "wrench deferral wrap operation");
        int cancel = body.once(call(INVOKEVIRTUAL, event, "setCanceled", "(Z)V"), "native wrench event cancellation");
        body.check(body.matches(use + 1, op(IFEQ)) && body.target(use + 1) > cancel &&
                        body.matches(cancel - 2, var(ALOAD, 0), op(ICONST_1)),
                "the wrapped false return must leave the interaction uncancelled");
        // Existence of an unused synthetic method is not enough: this is the constructor's registered callback.
        int references = 0;
        for (var m : main.methods) {
            for (var i : m.instructions) {
                if (i instanceof InvokeDynamicInsnNode dyn) {
                    for (Object arg : dyn.bsmArgs) {
                        if (arg instanceof Handle h && h.getOwner().equals(main.name) && h.getName().equals(listener) && h.getDesc().equals(desc)) {
                            need(m.name.equals("<init>") && h.getTag() == H_INVOKESTATIC, "MI wrench callback moved out of constructor");
                            var next = i.getNext();
                            while (next != null && next.getOpcode() <= 0) next = next.getNext();
                            need(next instanceof MethodInsnNode call && call.owner.equals("net/neoforged/bus/api/IEventBus")
                                    && call.name.equals("addListener"), "MI wrench callback is not the event-bus listener");
                            references++;
                        }
                    }
                }
            }
        }
        need(references == 1, "MI wrench callback registration disappeared or duplicated");
    }

    private static void machinePayload(MachineBytecode mi, ClassNode entity) throws IOException {
        var save = code(entity, "saveAdditional", NBT_IO, ACC_PUBLIC | ACC_FINAL, NOT_INSTANCE_CODE);
        var load = code(entity, "loadAdditional", NBT_IO, ACC_PUBLIC | ACC_FINAL, NOT_INSTANCE_CODE);
        save.once(call(INVOKEINTERFACE, MCMP, "writeNbt", NBT_IO), "native component serialization");
        load.exact("loadAdditional dispatches to the server component reader", var(ALOAD, 0), var(ALOAD, 1), var(ALOAD, 2),
                op(ICONST_0), call(INVOKEVIRTUAL, MBE, "load", READ_NBT), op(RETURN));
        code(entity, "load", READ_NBT, ACC_PUBLIC | ACC_FINAL, NOT_INSTANCE_CODE)
                .once(call(INVOKEINTERFACE, MCMP, "readNbt", READ_NBT), "native component deserialization");

        var orient = mi.type(ORIENTATION);
        var writeOrient = writer(orient);
        var readOrient = reader(orient);
        for (String key : Set.of("facingDirection", "outputDirection")) {
            field(orient, key, obj(DIR), ACC_PUBLIC, ACC_STATIC | ACC_FINAL);
            int r = readOrient.once(constant(key), key + " reader");
            readOrient.check(readOrient.matches(r, constant(key), call(INVOKEVIRTUAL, NBT, "getInt", GET_INT),
                            call(INVOKESTATIC, DIR, "from3DDataValue", "(I)" + obj(DIR)), member(PUTFIELD, ORIENTATION, key, obj(DIR))),
                    "decode " + key + " as the direction restored after onPlaced");
            int w = writeOrient.once(constant(key), key + " writer");
            writeOrient.check(writeOrient.matches(w, constant(key), var(ALOAD, 0), member(GETFIELD, ORIENTATION, key, obj(DIR)),
                            call(INVOKEVIRTUAL, DIR, "get3DDataValue", "()I"), call(INVOKEVIRTUAL, NBT, "putInt", PUT_INT)),
                    "encode " + key + " with the native direction index");
        }
        var owner = mi.type(PLACER);
        writer(owner).key(NBT, "placer", "putString", "(Ljava/lang/String;Ljava/lang/String;)V");
        reader(owner).key(NBT, "placer", "getString", "(Ljava/lang/String;)Ljava/lang/String;");
        code(owner, "onPlaced", "(" + obj(LIVING) + ")V", ACC_PUBLIC, NOT_INSTANCE_CODE).order(
                "associate the new placer, not the packed machine's former owner", typeInsn(INSTANCEOF, PLAYER),
                call(INVOKEVIRTUAL, LIVING, "getUUID", "()Ljava/util/UUID;"), member(PUTFIELD, PLACER, "placerId", "Ljava/util/UUID;"));
        itemPayload(mi.type(COMP + "CasingComponent"), "casing");
        itemPayload(mi.type(COMP + "RedstoneControlComponent"), "redstoneModuleStack");
        var energy = mi.type(COMP + "EnergyComponent");
        writer(energy).key(NBT, "storedEu", "putLong", PUT_LONG);
        reader(energy).key(NBT, "storedEu", "getLong", GET_LONG);
        var inv = mi.type(INV);
        var listHelper = mi.type(MI + "util/NbtHelper");
        var listIo = "(" + obj(NBT) + "Ljava/lang/String;" + LIST + "Ljava/util/function/Function;)V";
        var writeList = call(INVOKESTATIC, listHelper.name, "putList", listIo);
        var readList = call(INVOKESTATIC, listHelper.name, "getList", listIo);
        writer(inv).order("the native items and fluids list writers", constant("items"), writeList, constant("fluids"), writeList);
        reader(inv).order("the native items and fluids list readers", constant("items"), readList, constant("fluids"), readList);
        code(listHelper, "putList", listIo, ACC_STATIC, NON_CODE).once(
                call(INVOKEVIRTUAL, NBT, "put", "(Ljava/lang/String;" + obj(TAG) + ")" + obj(TAG)), "write the serialized list");
        code(listHelper, "getList", listIo, ACC_STATIC, NON_CODE).once(
                call(INVOKEVIRTUAL, NBT, "getList", "(Ljava/lang/String;I)" + obj(MC + "nbt/ListTag")), "read the serialized list");
        var crafter = mi.type(COMP + "CrafterComponent");
        for (String key : Set.of("usedEnergy", "recipeEnergy", "recipeMaxEu")) {
            writer(crafter).key(NBT, key, "putLong", PUT_LONG);
            var read = reader(crafter);
            int index = read.once(constant(key), key + " progress reader");
            // int -> long is the known truncating reader, bounded by the adapter. A fixed reader is also compatible.
            read.check(read.matches(index + 1, call(INVOKEVIRTUAL, NBT, "getInt", GET_INT), op(I2L), member(PUTFIELD, crafter.name, key, "J"))
                            || read.matches(index + 1, call(INVOKEVIRTUAL, NBT, "getLong", GET_LONG), member(PUTFIELD, crafter.name, key, "J")),
                    "recipe progress no longer restores " + key);
        }
        writer(crafter).key(NBT, "activeRecipe", "putString", "(Ljava/lang/String;Ljava/lang/String;)V");
        reader(crafter).key(NBT, "activeRecipe", "getString", "(Ljava/lang/String;)Ljava/lang/String;");
        var recipe = MACH + "recipe/MachineRecipeType";
        method(mi.type(MACH + "blockentities/AbstractCraftingMachineBlockEntity"), "recipeType", "()" + obj(recipe), ACC_PUBLIC, NOT_INSTANCE_CODE);
        method(mi.type(recipe), "getRecipe", "(" + obj(MC + "server/level/ServerLevel") + obj(MC + "resources/ResourceLocation")
                + ")" + obj(MC + "world/item/crafting/RecipeHolder"), ACC_PUBLIC, NOT_INSTANCE_CODE);
    }

    private static Code writer(ClassNode type) throws IOException { return code(type, "writeNbt", NBT_IO, ACC_PUBLIC, NOT_INSTANCE_CODE); }
    private static Code reader(ClassNode type) throws IOException { return code(type, "readNbt", READ_NBT, ACC_PUBLIC, NOT_INSTANCE_CODE); }

    private static void placedBase(MachineBytecode mi, ClassNode be) throws IOException {
        code(be, "onPlaced", ON_PLACED, ACC_PUBLIC, NOT_INSTANCE_CODE).exact("native onPlaced only applies orientation and ownership",
                var(ALOAD, 0), member(GETFIELD, MBE, "orientation", obj(ORIENTATION)), var(ALOAD, 1), var(ALOAD, 2),
                call(INVOKEVIRTUAL, ORIENTATION, "onPlaced", ON_PLACED), var(ALOAD, 0), member(GETFIELD, MBE, "placedBy", obj(PLACER)),
                var(ALOAD, 1), call(INVOKEVIRTUAL, PLACER, "onPlaced", "(" + obj(LIVING) + ")V"), op(RETURN));
        var orient = code(mi.type(ORIENTATION), "onPlaced", ON_PLACED, ACC_PUBLIC, NOT_INSTANCE_CODE);
        var directionOnly = call(INVOKEVIRTUAL, LIVING, "getNearestViewDirection", "()" + obj(DIR))
                .or(call(INVOKEVIRTUAL, LIVING, "getDirection", "()" + obj(DIR)))
                .or(call(INVOKEVIRTUAL, DIR, "getOpposite", "()" + obj(DIR)));
        var facing = member(PUTFIELD, ORIENTATION, "facingDirection", obj(DIR));
        var output = member(PUTFIELD, ORIENTATION, "outputDirection", obj(DIR));
        for (var i : orient.insns) {
            orient.check(!(i instanceof MethodInsnNode) || directionOnly.test(i), "onPlaced must not mutate decoded data through a new call");
            orient.check(i.getOpcode() != INVOKEDYNAMIC && i.getOpcode() != PUTSTATIC && i.getOpcode() != AASTORE
                            && (!(i instanceof FieldInsnNode write) || write.getOpcode() != PUTFIELD || facing.test(i) || output.test(i)),
                    "only facing/output may be reset in the orientation callback");
        }
        placedOverride(mi.type(HATCH), false);
    }

    private static void placedOverride(ClassNode type, boolean solar) throws IOException {
        var c = code(type, "onPlaced", ON_PLACED, ACC_PUBLIC, NOT_INSTANCE_CODE);
        String params = ORIENTATION + "$Params";
        var orientation = member(GETFIELD, type.name, "orientation", obj(ORIENTATION));
        var output = member(PUTFIELD, ORIENTATION, "outputDirection", obj(DIR));
        var unconditionallyPlaced = call(INVOKESPECIAL, MBE, "onPlaced", ON_PLACED);
        c.check(c.method.tryCatchBlocks.isEmpty() && c.matches(0, var(ALOAD, 0), var(ALOAD, 1), var(ALOAD, 2), unconditionallyPlaced,
                        var(ALOAD, 0), orientation, member(GETFIELD, ORIENTATION, "params", obj(params)), member(GETFIELD, params, "hasOutput", "Z"), op(IFEQ))
                        && c.target(8) == c.insns.size() - 1,
                "placement override must delegate and only adjust output direction");
        c.check(solar ? c.insns.size() == 14 && c.matches(9, var(ALOAD, 0), orientation,
                        member(GETSTATIC, DIR, "DOWN", obj(DIR)), output, op(RETURN))
                        : c.insns.size() == 17 && c.matches(9, var(ALOAD, 0), orientation, var(ALOAD, 0), orientation,
                                member(GETFIELD, ORIENTATION, "outputDirection", obj(DIR)), call(INVOKEVIRTUAL, DIR, "getOpposite", "()" + obj(DIR)), output, op(RETURN)),
                "only the native output override may be undone after onPlaced");
    }

    static void verifyAddon(String modId, MachineBytecode owner, MachineBytecode mi) throws IOException {
        verifyMachines(modId, owner, mi);
        if (modId.equals("mi_tweaks")) {
            for (String machine : Set.of("EUTransformerBlockEntity", "FluxTransformerBlockEntity")) {
                var type = owner.type("net/swedz/mi_tweaks/machine/blockentity/" + machine);
                registers(type, Set.of("casing", "energy", "redstoneControl"));
            }
        } else {
            String ei = "net/swedz/extended_industrialization/machines/";
            var calcification = owner.type(ei + "component/solar/boiler/SolarBoilerCalcificationComponent");
            writer(calcification).key(NBT, "calcification_ticks", "putLong", PUT_LONG);
            reader(calcification).key(NBT, "calcification_ticks", "getLong", GET_LONG);
            registers(owner.type(ei + "blockentity/SolarBoilerMachineBlockEntity"), Set.of("calcification", "inventory"));
            var pump = owner.type(ei + "blockentity/fluidharvesting/FluidHarvestingMachineBlockEntity$1");
            writer(pump).key(NBT, "pumpingTicks", "putInt", PUT_INT);
            reader(pump).key(NBT, "pumpingTicks", "getInt", GET_INT);
            var tiers = owner.type(ei + "component/TransformerTierComponent");
            var key = code(tiers, "nbtKey", "()Ljava/lang/String;", ACC_PRIVATE, NOT_INSTANCE_CODE);
            key.order("use distinct from/to casing keys", constant("from"), constant("to"), i -> i instanceof InvokeDynamicInsnNode d
                    && d.bsm.getOwner().equals("java/lang/invoke/StringConcatFactory") && d.bsmArgs.length == 1
                    && "casing_\u0001".equals(d.bsmArgs[0]));
            var nbtKey = call(INVOKEVIRTUAL, tiers.name, "nbtKey", "()Ljava/lang/String;");
            writer(tiers).order("write the transformer casing slot", nbtKey, itemWriter());
            reader(tiers).order("read the transformer casing slot", nbtKey, itemReader());
            registers(owner.type(ei + "blockentity/UniversalTransformerMachineBlockEntity"),
                    Set.of("transformerFrom", "transformerTo", "energy", "redstoneControl"));
        }
    }

    private static void registers(ClassNode type, Set<String> fields) throws IOException {
        boolean found = false;
        for (var m : type.methods) {
            if (!m.name.equals("<init>")) continue;
            var c = new Code(type.name, m);
            var register = call(INVOKEVIRTUAL, type.name, "registerComponents", "([" + obj(MCMP) + ")V");
            int after = 0;
            for (int i = 0; i < c.insns.size(); i++) {
                if (!register.test(c.insns.get(i))) continue;
                var registered = new HashSet<String>();
                for (int k = after; k < i - 1; k++) {
                    if (c.insns.get(k) instanceof org.objectweb.asm.tree.FieldInsnNode f && f.getOpcode() == GETFIELD
                            && f.owner.equals(type.name) && c.matches(k + 1, op(AASTORE))) registered.add(f.name);
                }
                if (registered.containsAll(fields)) found = true;
                after = i + 1;
            }
        }
        need(found, "missing native persistence components " + fields + " in " + type.name);
    }

    private static void itemPayload(ClassNode type, String key) throws IOException {
        writer(type).order("write item stack " + key, constant(key), itemWriter(),
                call(INVOKEVIRTUAL, NBT, "put", "(Ljava/lang/String;" + obj(TAG) + ")" + obj(TAG)));
        reader(type).order("read item stack " + key, constant(key),
                call(INVOKEVIRTUAL, NBT, "getCompound", "(Ljava/lang/String;)" + obj(NBT)), itemReader());
    }

    private static java.util.function.Predicate<org.objectweb.asm.tree.AbstractInsnNode> itemWriter() {
        return call(INVOKEVIRTUAL, STACK, "saveOptional", "(" + obj(PROVIDER) + ")" + obj(TAG));
    }

    private static java.util.function.Predicate<org.objectweb.asm.tree.AbstractInsnNode> itemReader() {
        return call(INVOKESTATIC, STACK, "parseOptional", "(" + obj(PROVIDER) + obj(NBT) + ")" + obj(STACK));
    }

    static void verifyMachines(String modId, MachineBytecode owner, MachineBytecode mi) throws IOException {
        // IDs, exact runtime BE classes and per-target NBT remain the adapter's table and worldless
        // round-trip, not a bytecode fingerprint. Here check every listed class and its placement path.
        var targets = new HashSet<String>();
        try (var input = IndustrialMachineContract.class.getResourceAsStream("/tsuwrench-industrial-ids.tsv")) {
            need(input != null, "Missing industrial target table");
            var reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
            for (String line; (line = reader.readLine()) != null;) {
                if (!line.startsWith(modId + ":")) continue;
                var row = line.split("\t", -1);
                need(row.length == 3, "Malformed industrial target row " + line);
                targets.add(row[1].replace('.', '/'));
            }
        }
        need(!targets.isEmpty(), "No audited industrial targets for " + modId);
        for (String target : targets) {
            var type = (target.startsWith(MI) ? mi : owner).type(target);
            need((type.access & ACC_ABSTRACT) == 0, "not a concrete industrial target " + target);
            var seen = new HashSet<String>();
            while (!MBE.equals(type.name)) {
                need(seen.add(type.name) && type.superName != null, "invalid industrial target hierarchy " + target);
                need(!type.name.equals(CONTROLLER), "industrial target is now a controller " + target);
                if (SOLAR.equals(type.name)) placedOverride(type, true);
                else need(HATCH.equals(type.name) || find(type, "onPlaced", ON_PLACED) == null,
                        "unknown industrial onPlaced override " + type.name);
                // The trial and placed BE must not acquire external state via a new lifecycle callback.
                for (String method : Set.of("setLevel", "onLoad", "setRemoved")) {
                    need(type.methods.stream().noneMatch(m -> m.name.equals(method)), "unknown industrial lifecycle method " + type.name + "." + method);
                }
                type = (type.superName.startsWith(MI) ? mi : owner).type(type.superName);
            }
        }
    }

    private IndustrialMachineContract() {}
}
