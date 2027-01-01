// Mixin service adapted from TSU Pack Fixes (MIT, see MixinSmoke.LICENSE).
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.launch.platform.container.ContainerHandleVirtual;
import org.spongepowered.asm.launch.platform.container.IContainerHandle;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;
import org.spongepowered.asm.mixin.transformer.IMixinTransformerFactory;
import org.spongepowered.asm.service.IClassBytecodeProvider;
import org.spongepowered.asm.service.IClassProvider;
import org.spongepowered.asm.service.IClassTracker;
import org.spongepowered.asm.service.IGlobalPropertyService;
import org.spongepowered.asm.service.IMixinAuditTrail;
import org.spongepowered.asm.service.IPropertyKey;
import org.spongepowered.asm.service.ITransformerProvider;
import org.spongepowered.asm.service.MixinService;
import org.spongepowered.asm.service.MixinServiceAbstract;

public final class MixinSmoke {
    public static void main(String[] args) throws IOException {
        MixinBootstrap.init();
        MixinEnvironment env = MixinEnvironment.getDefaultEnvironment();
        boolean client = args.length == 0;
        env.setSide(client ? MixinEnvironment.Side.CLIENT : MixinEnvironment.Side.SERVER);
        IMixinTransformer transformer = ((Service) MixinService.getService()).transformer();

        Mixins.addConfiguration("tsugeologycolonies.mixins.json");
        for (String name : List.of("com.minecolonies.core.entity.ai.workers.util.MinerLevel",
                "com.minecolonies.core.colony.buildings.modules.MinerLevelManagementModule",
                "com.minecolonies.core.entity.ai.workers.production.EntityAIStructureMiner")) {
            byte[] raw=MixinSmoke.class.getResourceAsStream("/"+name.replace('.','/')+".class").readAllBytes();
            byte[] patched=transformer.transformClass(env,name,raw);
            assert !Arrays.equals(raw,patched):name;
            var dest=java.nio.file.Path.of("patched", name.replace('.','/')+".class");
            java.nio.file.Files.createDirectories(dest.getParent());
            java.nio.file.Files.write(dest,patched);
            ClassNode node=new ClassNode();
            new ClassReader(patched).accept(node,0);
            if (name.endsWith("StructureMiner")) {
                for (var m:node.methods) for (var ins:m.instructions)
                    if (ins instanceof org.objectweb.asm.tree.FieldInsnNode f)
                        assert !f.owner.startsWith("su/tactics/geocolonies/mixin/"):f.owner;
                var method=node.methods.stream().filter(m->m.name.equals("triggerMinedBlock")).findFirst().orElseThrow();
                var calls=new java.util.ArrayList<String>();
                for (var ins:method.instructions)
                    if (ins instanceof org.objectweb.asm.tree.MethodInsnNode call) calls.add(call.name);
                assert !calls.contains("isLuckyBlock") && calls.contains("triggerMinedBlock")
                    && calls.contains("isOre") && calls.contains("increment")
                    && calls.stream().anyMatch(x->x.contains("geoLuckyOre")):calls;
                var guard=node.methods.stream().filter(m->m.name.contains("geoLuckyOre")).findFirst().orElseThrow();
                var checks=new java.util.ArrayList<String>();
                for (var ins:guard.instructions)
                    if (ins instanceof org.objectweb.asm.tree.MethodInsnNode call) checks.add(call.name);
                assert checks.equals(List.of("disabled","isLuckyBlock")):checks;
            }
        }
        System.out.println("Mixin and lucky guard OK "+env.getSide());
    }
    public static final class Service extends MixinServiceAbstract implements IClassProvider, IClassBytecodeProvider {
        public String getName() { return "geocolonies-bytecode-smoke"; }
        public boolean isValid() { return true; }
        public MixinEnvironment.Phase getInitialPhase() { return MixinEnvironment.Phase.DEFAULT; }
        public MixinEnvironment.CompatibilityLevel getMaxCompatibilityLevel() { return MixinEnvironment.CompatibilityLevel.JAVA_25; }
        public IClassProvider getClassProvider() { return this; }
        public IClassBytecodeProvider getBytecodeProvider() { return this; }
        public ITransformerProvider getTransformerProvider() { return null; }
        public IClassTracker getClassTracker() { return null; }
        public IMixinAuditTrail getAuditTrail() { return null; }
        public Collection<String> getPlatformAgents() { return List.of(); }
        public IContainerHandle getPrimaryContainer() { return new ContainerHandleVirtual("geocolonies-smoke"); }
        public InputStream getResourceAsStream(String name) { return getClass().getClassLoader().getResourceAsStream(name); }
        public URL[] getClassPath() { return new URL[0]; }
        public Class<?> findClass(String name) throws ClassNotFoundException { return findClass(name, false); }
        public Class<?> findClass(String name, boolean initialize) throws ClassNotFoundException {
            return Class.forName(name, initialize, getClass().getClassLoader());
        }
        public Class<?> findAgentClass(String name, boolean initialize) throws ClassNotFoundException { return findClass(name, initialize); }
        public ClassNode getClassNode(String name) throws ClassNotFoundException, IOException { return getClassNode(name, false, 0); }
        public ClassNode getClassNode(String name, boolean ignored) throws ClassNotFoundException, IOException { return getClassNode(name, ignored, 0); }
        public ClassNode getClassNode(String name, boolean ignored, int flags) throws ClassNotFoundException, IOException {
            try (var in = getResourceAsStream(name.replace('.', '/') + ".class")) {
                if (in == null) throw new ClassNotFoundException(name);
                ClassNode cn = new ClassNode();
                new ClassReader(in).accept(cn, flags);
                return cn;
            }
        }
        IMixinTransformer transformer() { return getInternal(IMixinTransformerFactory.class).createTransformer(); }
    }

    public static final class Properties implements IGlobalPropertyService {
        private final HashMap<IPropertyKey, Object> values = new HashMap<>();
        private record Key(String name) implements IPropertyKey {}
        public IPropertyKey resolveKey(String name) { return new Key(name); }
        @SuppressWarnings("unchecked") public <T> T getProperty(IPropertyKey key) { return (T) values.get(key); }
        public void setProperty(IPropertyKey key, Object value) { values.put(key, value); }
        @SuppressWarnings("unchecked") public <T> T getProperty(IPropertyKey key, T fallback) { return (T) values.getOrDefault(key, fallback); }
        public String getPropertyString(IPropertyKey key, String fallback) { return String.valueOf(values.getOrDefault(key, fallback)); }
    }
}
