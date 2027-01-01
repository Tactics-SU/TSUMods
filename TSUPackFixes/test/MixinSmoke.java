package su.tactics.tsufixes.nc;

import com.llamalad7.mixinextras.MixinExtrasBootstrap;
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

/** Apply only our NC mixin config to original bytes without defining target classes or starting FML/game. */
public final class MixinSmoke {
    private static final String SCREEN = "igentuman.nc.screen.UniversalProcessorScreen";
    private static final List<String> TARGETS = List.of("igentuman.nc.setup.entries.Processors",
            "igentuman.nc.block_entity.GlobalBlockEntity", "igentuman.nc.recipe.RecipeInfo",
            "igentuman.nc.container.UniversalProcessorContainer", SCREEN);
    private static final List<String> NO_DISMANTLE = List.of("igentuman.nc.block.UniversalProcessorBlock",
            "appeng.hooks.WrenchHook", "net.minecraft.server.level.ServerPlayerGameMode");

    public static void main(String[] args) throws IOException {
        MixinBootstrap.init();
        MixinEnvironment env = MixinEnvironment.getDefaultEnvironment();
        boolean client = args.length == 0;
        env.setSide(client ? MixinEnvironment.Side.CLIENT : MixinEnvironment.Side.SERVER);
        IMixinTransformer transformer = ((Service) MixinService.getService()).transformer();
        MixinExtrasBootstrap.init();
        Mixins.addConfiguration("tsufixes.nc.mixins.json");
        for (String target : java.util.stream.Stream.concat(TARGETS.stream(), NO_DISMANTLE.stream()).toList()) {
            byte[] original;
            try (var in = MixinSmoke.class.getResourceAsStream('/' + target.replace('.', '/') + ".class")) {
                if (in == null) throw new IOException(target);
                original = in.readAllBytes();
            }
            byte[] result = transformer.transformClass(env, target, original);
            boolean applied = !Arrays.equals(original, result);
            if (applied != (!NO_DISMANTLE.contains(target) && (client || !SCREEN.equals(target)))) {
                throw new AssertionError("Unexpected transform: " + target);
            }
            ClassNode transformed = new ClassNode();
            new ClassReader(result).accept(transformed, ClassReader.SKIP_DEBUG);
            if (SCREEN.equals(target) && client && transformed.methods.stream().noneMatch(m -> m.name.equals("mouseClicked") && m.desc.equals("(DDI)Z"))) {
                throw new AssertionError("No screen override");
            }
            if (target.endsWith("UniversalProcessorContainer") && transformed.methods.stream().noneMatch(m -> m.name.equals("clickMenuButton"))) {
                throw new AssertionError("No menu override");
            }
        }
        System.out.println("PASS: isolated Mixin application, " + env.getSide());
    }

    public static final class Service extends MixinServiceAbstract implements IClassProvider, IClassBytecodeProvider {
        public String getName() { return "nc-bytecode-smoke"; }
        public boolean isValid() { return true; }
        public MixinEnvironment.Phase getInitialPhase() { return MixinEnvironment.Phase.DEFAULT; }
        public MixinEnvironment.CompatibilityLevel getMaxCompatibilityLevel() { return MixinEnvironment.CompatibilityLevel.JAVA_21; }
        public IClassProvider getClassProvider() { return this; }
        public IClassBytecodeProvider getBytecodeProvider() { return this; }
        public ITransformerProvider getTransformerProvider() { return null; }
        public IClassTracker getClassTracker() { return null; }
        public IMixinAuditTrail getAuditTrail() { return null; }
        public Collection<String> getPlatformAgents() { return List.of(); }
        public IContainerHandle getPrimaryContainer() { return new ContainerHandleVirtual("nc-smoke"); }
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
