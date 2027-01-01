package su.tactics.tsurails.compat;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

/** Inspect untransformed classes without loading a mixin target early. */
public final class ColonyPlugin implements IMixinConfigPlugin {
    private static final String PATH = "com/minecolonies/core/entity/pathfinding/";
    private static final String NAV = PATH + "navigation/AbstractAdvancedPathNavigate";
    private static final String CACHE = PATH + "world/CachingBlockLookup";
    private static final String OPTIONS = PATH + "PathingOptions";
    private static final String NODE = PATH + "MNode";

    interface Source { ClassNode read(String internalName) throws IOException, ClassNotFoundException; }
    private static boolean method(ClassNode n, String name, String descriptor, int access) {
        return n.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(descriptor)
            && (m.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | access)) == access);
    }
    private static boolean field(ClassNode n, String name, String descriptor, int access) {
        return n.fields.stream().anyMatch(f -> f.name.equals(name) && f.desc.equals(descriptor)
            && (f.access & (Opcodes.ACC_STATIC | access)) == access);
    }
    static boolean compatible(Source source, ClassNode target, String mixin) throws IOException, ClassNotFoundException {
        if (mixin.endsWith(".SignalWait")) {
            return NAV.equals(target.superName) && method(target,"tick","()V",Opcodes.ACC_PUBLIC)
                && method(source.read(NAV),"getOurEntity","()Lnet/minecraft/world/entity/Mob;",Opcodes.ACC_PUBLIC);
        }
        if (!mixin.endsWith(".RailEdges")) return false;
        ClassNode node = source.read(NODE);
        return method(target,"exploreInDirection","(L"+NODE+";III)V",0)
            && field(target,"cachedBlockLookup","L"+CACHE+";",0)
            && field(target,"pathingOptions","L"+OPTIONS+";",0)
            && List.of("x","y","z").stream().allMatch(axis -> field(node,axis,"I",Opcodes.ACC_PUBLIC))
            && method(source.read(OPTIONS),"canUseRails","()Z",Opcodes.ACC_PUBLIC)
            && method(source.read(CACHE),"getBlockState","(III)Lnet/minecraft/world/level/block/state/BlockState;",Opcodes.ACC_PUBLIC);
    }
    public boolean shouldApplyMixin(String target, String mixin) {
        Source source = name -> MixinService.getService().getBytecodeProvider().getClassNode(name.replace('/','.'),false);
        try {
            ClassNode type;
            try { type = source.read(target); }
            catch (ClassNotFoundException absent) { return false; }
            if (compatible(source,type,mixin)) return true;
            System.getLogger("tsurails").log(System.Logger.Level.WARNING,"Unsupported MineColonies contract: disabling "+mixin);
        } catch (IOException | ClassNotFoundException | RuntimeException | LinkageError failure) {
            System.getLogger("tsurails").log(System.Logger.Level.WARNING,"Disabling "+mixin,failure);
        }
        return false;
    }
    public void onLoad(String pkg) {}
    public String getRefMapperConfig() { return null; }
    public void acceptTargets(Set<String> own, Set<String> other) {}
    public List<String> getMixins() { return null; }
    public void preApply(String target, ClassNode node, String name, IMixinInfo info) {}
    public void postApply(String target, ClassNode node, String name, IMixinInfo info) {}
}
