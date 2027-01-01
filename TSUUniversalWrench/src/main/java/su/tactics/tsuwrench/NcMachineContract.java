package su.tactics.tsuwrench;

import static org.objectweb.asm.Opcodes.*;
import static su.tactics.tsuwrench.MachineBytecode.*;
import static su.tactics.tsuwrench.MachinePlatformContract.*;

import java.io.IOException;
import org.objectweb.asm.tree.MethodInsnNode;

final class NcMachineContract {
    static final String NC = "igentuman/nc/";
    static final String PROCESSOR = NC + "block/UniversalProcessorBlock";
    static final String PROCESSOR_BE = NC + "block_entity/UniversalProcessorBE";
    static final String GLOBAL = NC + "block_entity/GlobalBlockEntity";
    static final String ENERGY = NC + "handler/energy/LargeEnergyStorage";
    private static final String BASE = MC + "world/level/block/BaseEntityBlock";
    private static final String CONTENT = NC + "handler/SidedContentHandler";
    private static final String PROPERTIES = MC + "world/level/block/state/properties/";
    private static final String DIRECTION = obj(PROPERTIES + "DirectionProperty");
    private static final String BOOLEAN = obj(PROPERTIES + "BooleanProperty");
    private static final String PUT = "(Ljava/lang/String;" + obj(TAG) + ")" + obj(TAG);
    private static final String GET_COMPOUND = "(Ljava/lang/String;)" + obj(NBT);
    private static final String SAVE_TAG = "(" + obj(PROVIDER) + ")" + obj(TAG);
    private static final String SAVE_COMPOUND = "(" + obj(PROVIDER) + ")" + obj(NBT);
    private static final String LOAD_TAG = "(" + obj(PROVIDER) + obj(TAG) + ")V";
    private static final String LOAD_COMPOUND = "(" + obj(PROVIDER) + obj(NBT) + ")V";

    static void verify(MachineBytecode nc) throws IOException {
        var block = nc.type(PROCESSOR);
        var processor = nc.type(PROCESSOR_BE);
        var global = nc.type(GLOBAL);
        need((block.access & ACC_PUBLIC) != 0 && (processor.access & ACC_PUBLIC) != 0
                        && (global.access & ACC_PUBLIC) != 0 && BASE.equals(block.superName)
                        && GLOBAL.equals(processor.superName) && BE.equals(global.superName), "NC processor hierarchy");
        field(global, "name", "Ljava/lang/String;", ACC_PUBLIC, ACC_STATIC);
        field(block, "FACING", DIRECTION, ACC_PUBLIC | ACC_STATIC | ACC_FINAL, 0);
        field(block, "POWERED", BOOLEAN, ACC_PUBLIC | ACC_STATIC | ACC_FINAL, 0);
        String builder = MC + "world/level/block/state/StateDefinition$Builder";
        code(block, "createBlockStateDefinition", "(" + obj(builder) + ")V", ACC_PROTECTED, NOT_INSTANCE_CODE).exact(
                "the packed item preserves exactly the two processor state properties", var(ALOAD, 1), op(ICONST_2),
                typeInsn(ANEWARRAY, PROPERTIES + "Property"), op(DUP), op(ICONST_0), member(GETSTATIC, PROCESSOR, "FACING", DIRECTION),
                op(AASTORE), op(DUP), op(ICONST_1), member(GETSTATIC, PROCESSOR, "POWERED", BOOLEAN), op(AASTORE),
                call(INVOKEVIRTUAL, builder, "add", "([" + obj(PROPERTIES + "Property") + ")" + obj(builder)), op(POP), op(RETURN));
        need(find(block, "setPlacedBy", SET_PLACED) == null, "NC must leave decoded placement state alone");
        method(block, "newBlockEntity", "(" + obj(POS) + obj(STATE) + ")" + obj(BE), ACC_PUBLIC, NOT_INSTANCE_CODE);
        var drops = code(global, "drops", "()V", ACC_PUBLIC, NOT_INSTANCE_CODE);
        var itemHandler = NC + "handler/sided/ItemCapabilityHandler";
        var scatter = call(INVOKESTATIC, MC + "world/Containers", "dropItemStack", "(" + obj(LEVEL) + "DDD" + obj(STACK) + ")V");
        var ordinarySpill = scatter.or(call(INVOKEVIRTUAL, CONTENT, "hasItemCapability", "()Z"))
                .or(call(INVOKEVIRTUAL, CONTENT, "getItemHandler", "()" + obj(itemHandler)))
                .or(call(INVOKEVIRTUAL, itemHandler, "getSlots", "()I"))
                .or(call(INVOKEVIRTUAL, itemHandler, "getStackInSlot", "(I)" + obj(STACK)))
                .or(call(INVOKEVIRTUAL, STACK, "isEmpty", "()Z"))
                .or(call(INVOKEVIRTUAL, POS, "getX", "()I")).or(call(INVOKEVIRTUAL, POS, "getY", "()I"))
                .or(call(INVOKEVIRTUAL, POS, "getZ", "()I"));
        drops.once(scatter, "scatter the same serialized inventory");
        for (var i : drops.insns) {
            drops.check(!(i instanceof MethodInsnNode) || ordinarySpill.test(i), "unrecognized effect inside suppressed drops()");
            drops.check(i.getOpcode() != INVOKEDYNAMIC && i.getOpcode() != PUTFIELD && i.getOpcode() != PUTSTATIC,
                    "unrecognized state mutation inside suppressed drops()");
        }
        need(find(processor, "drops", "()V") == null && find(processor, "saveAdditional", NBT_IO) == null
                && find(processor, "loadAdditional", NBT_IO) == null, "NC processor overrides native drops or storage contract");

        // The only direct content scatter must be the one operation we wrap. Match the small
        // guard and unchanged super call, not the implementation of drops() or unrelated logic.
        var remove = injected(block, "onRemove", ON_REMOVE, ACC_PROTECTED, NOT_INSTANCE_CODE);
        remove.exact("the target BE's drops() is the only content path; super removal stays outside the guard",
                var(ALOAD, 1), var(ALOAD, 4), call(INVOKEVIRTUAL, STATE, "getBlock", "()" + obj(BLOCK)),
                call(INVOKEVIRTUAL, STATE, "is", "(" + obj(BLOCK) + ")Z"), op(IFNE), var(ALOAD, 2), var(ALOAD, 3),
                call(INVOKEVIRTUAL, LEVEL, "getBlockEntity", LOOKUP_BE), var(ASTORE, 6), var(ALOAD, 6),
                typeInsn(INSTANCEOF, GLOBAL), op(IFEQ), var(ALOAD, 6), typeInsn(CHECKCAST, GLOBAL), var(ASTORE, 7),
                var(ALOAD, 7), call(INVOKEVIRTUAL, GLOBAL, "drops", "()V"), var(ALOAD, 0), var(ALOAD, 1), var(ALOAD, 2),
                var(ALOAD, 3), var(ALOAD, 4), var(ILOAD, 5), call(INVOKESPECIAL, BASE, "onRemove", ON_REMOVE), op(RETURN));
        remove.check(remove.target(4) == 17 && remove.target(11) == 17, "state/type guards must skip only the drop call");

        var save = code(global, "saveAdditional", NBT_IO, ACC_PROTECTED, NOT_INSTANCE_CODE);
        var load = code(global, "loadAdditional", NBT_IO, ACC_PROTECTED, NOT_INSTANCE_CODE);
        save.order("save the native extra processor data", var(ALOAD, 0), var(ALOAD, 1),
                call(INVOKEVIRTUAL, GLOBAL, "saveFullTagData", "(" + obj(NBT) + ")V"));
        load.order("read the native extra processor data", var(ALOAD, 0), var(ALOAD, 1),
                call(INVOKEVIRTUAL, GLOBAL, "readTagData", "(" + obj(NBT) + ")V"));
        entry(save, load, GLOBAL, "ContentHandler", "contentHandler", CONTENT, true);
        entry(save, load, GLOBAL, "Energy", "energyStorage", ENERGY, false);
        String recipe = NC + "recipe/RecipeInfo";
        save.order("write recipe progress", constant("RecipeInfo"), member(GETFIELD, GLOBAL, "recipeInfo", obj(recipe)),
                call(INVOKEVIRTUAL, recipe, "save", "()" + obj(TAG)), call(INVOKEVIRTUAL, NBT, "put", PUT));
        load.order("read recipe progress", member(GETFIELD, GLOBAL, "recipeInfo", obj(recipe)), constant("RecipeInfo"),
                call(INVOKEVIRTUAL, NBT, "getCompound", GET_COMPOUND), call(INVOKEVIRTUAL, recipe, "load", "(" + obj(TAG) + ")V"));

        var content = nc.type(CONTENT);
        var writeContent = code(content, "serializeNBT", SAVE_COMPOUND, ACC_PUBLIC, NOT_INSTANCE_CODE);
        var readContent = code(content, "deserializeNBT", LOAD_COMPOUND, ACC_PUBLIC, NOT_INSTANCE_CODE);
        for (String kind : new String[]{"Item", "Fluid"}) {
            String handler = NC + "handler/sided/" + kind + "CapabilityHandler";
            entry(writeContent, readContent, CONTENT, kind + "Handler", kind.toLowerCase(java.util.Locale.ROOT) + "Handler", handler, true);
            var type = nc.type(handler);
            var write = code(type, "serializeNBT", SAVE_COMPOUND, ACC_PUBLIC, NOT_INSTANCE_CODE);
            var read = code(type, "deserializeNBT", LOAD_COMPOUND, ACC_PUBLIC, NOT_INSTANCE_CODE);
            String internal = kind.equals("Item") ? NEO + "items/ItemStackHandler" : NC + "handler/fluid/FluidStackHandler";
            entry(write, read, handler, kind + "s", "internal", internal, true);
            write.order("write side mapping", constant("SideMap"), call(INVOKEVIRTUAL, handler, "serializeSideMap", "()" + obj(NBT)),
                    call(INVOKEVIRTUAL, NBT, "put", PUT));
            read.order("read side mapping", constant("SideMap"), call(INVOKEVIRTUAL, NBT, "getCompound", GET_COMPOUND),
                    call(INVOKEVIRTUAL, handler, "deserializeSideMap", "(" + obj(NBT) + ")V"));
        }
        var energy = nc.type(ENERGY);
        var writeEnergy = code(energy, "serializeNBT", SAVE_TAG, ACC_PUBLIC, NOT_INSTANCE_CODE);
        var readEnergy = code(energy, "deserializeNBT", LOAD_TAG, ACC_PUBLIC, NOT_INSTANCE_CODE);
        var getLong = call(INVOKEVIRTUAL, NBT, "getLong", "(Ljava/lang/String;)J");
        var clamp = call(INVOKESTATIC, "java/lang/Math", "clamp", "(JJJ)J");
        int cap = readEnergy.once(member(PUTFIELD, ENERGY, "capacity", "J"), "stored capacity restore");
        readEnergy.check(readEnergy.matches(cap - 2, constant("capacity"), getLong, member(PUTFIELD, ENERGY, "capacity", "J"),
                        var(ALOAD, 0), var(ALOAD, 3), constant("energy"), getLong, op(LCONST_0), var(ALOAD, 0),
                        member(GETFIELD, ENERGY, "capacity", "J"), clamp, member(PUTFIELD, ENERGY, "energy", "J")),
                "restore long FE using the saved capacity, not nominal capacity");
        writeEnergy.key(NBT, "energy", "putLong", "(Ljava/lang/String;J)V");
        writeEnergy.key(NBT, "capacity", "putLong", "(Ljava/lang/String;J)V");
    }

    private static void entry(Code save, Code load, String owner, String key, String field, String type,
                              boolean compound) throws IOException {
        var write = call(INVOKEVIRTUAL, type, "serializeNBT", compound ? SAVE_COMPOUND : SAVE_TAG);
        var read = call(INVOKEVIRTUAL, type, "deserializeNBT", compound ? LOAD_COMPOUND : LOAD_TAG);
        var handler = member(GETFIELD, owner, field, obj(type));
        var get = call(INVOKEVIRTUAL, NBT, compound ? "getCompound" : "get",
                compound ? GET_COMPOUND : "(Ljava/lang/String;)" + obj(TAG));
        int writer = save.once(write, key + " writer");
        int reader = load.once(read, key + " reader");
        save.check(save.matches(writer - 4, constant(key), var(ALOAD, 0), handler, op(ALOAD), write,
                call(INVOKEVIRTUAL, NBT, "put", PUT)), "serialize the actual " + field + " into " + key);
        load.check(load.matches(reader - 5, handler, op(ALOAD), op(ALOAD), constant(key), get, read),
                "restore the actual " + field + " from " + key);
    }

    private NcMachineContract() {}
}
