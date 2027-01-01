package su.tactics.tsuwrench;

import static org.objectweb.asm.Opcodes.*;
import static su.tactics.tsuwrench.MachineBytecode.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.neoforged.fml.loading.LoadingModList;

/** The stock 1.21.1 placement path is shared by the NC and industrial payloads. */
final class MachinePlatformContract {
    static final String MC = "net/minecraft/";
    static final String LEVEL = MC + "world/level/Level";
    static final String POS = MC + "core/BlockPos";
    static final String STATE = MC + "world/level/block/state/BlockState";
    static final String BLOCK = MC + "world/level/block/Block";
    static final String BE = MC + "world/level/block/entity/BlockEntity";
    static final String PLAYER = MC + "world/entity/player/Player";
    static final String LIVING = MC + "world/entity/LivingEntity";
    static final String ITEM = MC + "world/item/Item";
    static final String STACK = MC + "world/item/ItemStack";
    static final String BLOCK_ITEM = MC + "world/item/BlockItem";
    static final String NBT = MC + "nbt/CompoundTag";
    static final String TAG = MC + "nbt/Tag";
    static final String PROVIDER = MC + "core/HolderLookup$Provider";
    static final String DIR = MC + "core/Direction";
    static final String NEO = "net/neoforged/neoforge/";
    static final String IRESULT = MC + "world/InteractionResult";
    static final String ON_REMOVE = "(" + obj(STATE) + obj(LEVEL) + obj(POS) + obj(STATE) + "Z)V";
    static final String SET_PLACED = "(" + obj(LEVEL) + obj(POS) + obj(STATE) + obj(LIVING) + obj(STACK) + ")V";
    static final String ON_PLACED = "(" + obj(LIVING) + obj(STACK) + ")V";
    static final String LOOKUP_BE = "(" + obj(POS) + ")" + obj(BE);
    static final String NBT_IO = "(" + obj(NBT) + obj(PROVIDER) + ")V";
    static final int NON_CODE = ACC_ABSTRACT | ACC_NATIVE;
    static final int NOT_INSTANCE_CODE = ACC_STATIC | NON_CODE;

    static MachineBytecode discovered(LoadingModList mods) {
        var game = mods.getModFileById("minecraft");
        var neo = mods.getModFileById("neoforge");
        return fromPaths(name -> {
            // Production may expose the engine as a union of base SRG and patched classes.
            // Resolve through FML's ModFile rather than selecting a physical engine archive.
            Path path = name.startsWith(NEO) && neo != null ? neo.getFile().findResource(name) : null;
            if (path != null && Files.exists(path)) return path;
            return game == null ? null : game.getFile().findResource(name);
        });
    }

    static void blockItem(MachineBytecode platform) throws IOException {
        var blockItem = platform.type(BLOCK_ITEM);
        var place = code(blockItem, "place", "(" + obj(MC + "world/item/context/BlockPlaceContext") + ")" + obj(IRESULT),
                ACC_PUBLIC, NOT_INSTANCE_CODE);
        var components = "(" + obj(LEVEL) + obj(POS) + obj(STACK) + ")V";
        var entityTag = "(" + obj(POS) + obj(LEVEL) + obj(PLAYER) + obj(STACK) + obj(STATE) + ")Z";
        var stateTag = "(" + obj(POS) + obj(LEVEL) + obj(STACK) + obj(STATE) + ")" + obj(STATE);
        var vanillaEntityTag = "(" + obj(LEVEL) + obj(PLAYER) + obj(POS) + obj(STACK) + ")Z";
        var loadTag = "(" + obj(BE) + obj(PROVIDER) + ")Z";
        var customData = MC + "world/item/component/CustomData";
        place.order("apply state, BE data and components before setPlacedBy",
                call(INVOKEVIRTUAL, BLOCK_ITEM, "updateBlockStateFromTag", stateTag),
                call(INVOKEVIRTUAL, BLOCK_ITEM, "updateCustomBlockEntityTag", entityTag),
                call(INVOKESTATIC, BLOCK_ITEM, "updateBlockEntityComponents", components),
                call(INVOKEVIRTUAL, BLOCK, "setPlacedBy", SET_PLACED));
        code(blockItem, "updateBlockStateFromTag", stateTag, 0, NOT_INSTANCE_CODE).once(
                component("BLOCK_STATE"), "BLOCK_STATE placement reader");
        code(blockItem, "updateCustomBlockEntityTag", entityTag, 0, NOT_INSTANCE_CODE).once(
                call(INVOKESTATIC, BLOCK_ITEM, "updateCustomBlockEntityTag", vanillaEntityTag), "native BE tag reader");
        var vanilla = code(blockItem, "updateCustomBlockEntityTag", vanillaEntityTag, ACC_STATIC, NON_CODE);
        int data = vanilla.once(component("BLOCK_ENTITY_DATA"), "native block entity component");
        int requiresOp = vanilla.once(call(INVOKEVIRTUAL, BE, "onlyOpCanSetNbt", "()Z"), "native BE permission gate");
        int hasOp = vanilla.once(call(INVOKEVIRTUAL, PLAYER, "canUseGameMasterBlocks", "()Z"), "native player permission gate");
        int apply = vanilla.once(call(INVOKEVIRTUAL, customData, "loadInto", loadTag), "native block entity tag application");
        int noPerm = vanilla.target(hasOp + 1);
        vanilla.check(data < requiresOp && vanilla.matches(requiresOp + 1, op(IFEQ), var(ALOAD, 1), op(IFNULL), var(ALOAD, 1))
                        && hasOp == requiresOp + 5 && vanilla.matches(hasOp + 1, op(IFEQ))
                        && vanilla.target(requiresOp + 1) == hasOp + 2 && vanilla.target(requiresOp + 3) == noPerm
                        && apply < noPerm && vanilla.matches(noPerm, op(ICONST_0), op(IRETURN)),
                "the server must not apply NBT after its native permission check fails");
        code(platform.type(customData), "loadInto", loadTag, ACC_PUBLIC, NOT_INSTANCE_CODE).order(
                "native placement uses the same loadCustomOnly path as the MI pre-removal trial",
                call(INVOKEVIRTUAL, BE, "loadCustomOnly", NBT_IO));
        var be = platform.type(BE);
        code(be, "loadCustomOnly", NBT_IO, ACC_PUBLIC | ACC_FINAL, NOT_INSTANCE_CODE).exact(
                "loadCustomOnly must delegate directly to the subclass reader", var(ALOAD, 0), var(ALOAD, 1), var(ALOAD, 2),
                call(INVOKEVIRTUAL, BE, "loadAdditional", NBT_IO), op(RETURN));
        code(be, "saveWithoutMetadata", "(" + obj(PROVIDER) + ")" + obj(NBT), ACC_PUBLIC | ACC_FINAL, NOT_INSTANCE_CODE)
                .once(call(INVOKEVIRTUAL, BE, "saveAdditional", NBT_IO), "subclass save hook");
    }

    static void industrialPlacement(MachineBytecode platform) throws IOException {
        blockItem(platform);
        var blockItem = platform.type(BLOCK_ITEM);
        injected(blockItem, "updateBlockEntityComponents", "(" + obj(LEVEL) + obj(POS) + obj(STACK) + ")V",
                ACC_STATIC, NON_CODE).once(call(INVOKEVIRTUAL, BE, "applyComponentsFromItemStack", "(" + obj(STACK) + ")V"),
                "component-transfer wrap operation");
        String hooks = NEO + "common/CommonHooks";
        String ctx = MC + "world/item/context/UseOnContext";
        String useOn = "(" + obj(ctx) + ")" + obj(IRESULT);
        var transaction = injected(platform.type(hooks), "onPlaceItemIntoWorld", useOn, ACC_PUBLIC | ACC_STATIC, NON_CODE);
        String snap = NEO + "common/util/BlockSnapshot";
        String events = NEO + "event/EventHooks";
        var onPlace = call(INVOKESTATIC, events, "onBlockPlace", "(" + obj(MC + "world/entity/Entity") + obj(snap) + obj(DIR) + ")Z");
        var restore = call(INVOKEVIRTUAL, snap, "restore", "(I)Z");
        int event = transaction.once(onPlace, "single-block place permission event");
        int rollback = transaction.once(restore, "provisional snapshot rollback");
        transaction.order("capture placement before testing rights, then roll back on cancellation",
                member(PUTFIELD, LEVEL, "captureBlockSnapshots", "Z"), call(INVOKEVIRTUAL, ITEM, "useOn", useOn),
                onPlace, member(GETSTATIC, IRESULT, "FAIL", obj(IRESULT)), restore);
        // Both NeoForge event branches store the cancellation flag used to skip rollback on success.
        transaction.check(event + 2 < rollback && transaction.insns.get(event + 1) instanceof org.objectweb.asm.tree.VarInsnNode store
                        && store.getOpcode() == ISTORE && transaction.matches(event + 2, var(ILOAD, store.var), op(IFEQ))
                        && transaction.target(event + 3) > rollback,
                "cancellation must select FAIL and restore the provisional block before returning");
    }

    private static java.util.function.Predicate<org.objectweb.asm.tree.AbstractInsnNode> component(String name) {
        return member(GETSTATIC, MC + "core/component/DataComponents", name, obj(MC + "core/component/DataComponentType"));
    }

    private MachinePlatformContract() {}
}
