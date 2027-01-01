package su.tactics.tsufixes.nc;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.service.MixinService;

/** Apply Mixin to original Copycats, then substitute game boundaries for an offline lifecycle test. */
public final class CopycatsSmoke extends ClassLoader {
    private static final String TARGET = "com.copycatsplus.copycats.compat.recipe_viewers.CopycatsEMI";
    private static final String HELPER = "su.tactics.tsufixes.client.CopycatsIndex";
    private static final String SELF = CopycatsSmoke.class.getName().replace('.', '/');
    public record Item(int id) {
        public Integer getId() { return id; }
        public Item asItem() { return this; }
    }
    public record Stack(Object getKey) {}
    public interface Registry { void removeEmiStacks(Predicate<Stack> predicate); }
    public interface Bus { void addListener(Class<?> type, Consumer<Object> listener); }
    private static Consumer<Object> tick;
    public static final Bus EVENT_BUS = (type, listener) -> { assert tick == null; tick = listener; };
    public static final List<Item> DECORATIVE = IntStream.range(0,27).mapToObj(Item::new).toList();
    public static final List<Item> FUNCTIONAL = IntStream.range(27,45).mapToObj(Item::new).toList();
    private static Set<Integer> off = Set.of();
    private static boolean loaded;
    private static int reloads;
    public static boolean isEnabled(Integer id) { return !off.contains(id); }
    public static boolean isLoaded() { return loaded; }
    public static void reload() { assert loaded; reloads++; loaded = false; }
    private static final CopycatsSmoke CLIENT = new CopycatsSmoke();
    public static CopycatsSmoke getInstance() { return CLIENT; }
    public Object level = this, player = this;

    private Class<?> define(String name, byte[] bytes) {
        var names = Map.ofEntries(
            Map.entry("com/copycatsplus/copycats/CCCreativeTabs", SELF),
            Map.entry("com/copycatsplus/copycats/config/FeatureToggle", SELF),
            Map.entry("com/tterrag/registrate/util/entry/ItemProviderEntry", SELF+"$Item"),
            Map.entry("net/minecraft/world/item/Item", SELF+"$Item"),
            Map.entry("net/minecraft/resources/ResourceLocation", "java/lang/Integer"),
            Map.entry("dev/emi/emi/api/EmiRegistry", SELF+"$Registry"),
            Map.entry("dev/emi/emi/api/stack/EmiStack", SELF+"$Stack"),
            Map.entry("dev/emi/emi/runtime/EmiReloadManager", SELF),
            Map.entry("net/minecraft/client/Minecraft", SELF),
            Map.entry("net/minecraft/client/multiplayer/ClientLevel", "java/lang/Object"),
            Map.entry("net/minecraft/client/player/LocalPlayer", "java/lang/Object"),
            Map.entry("net/neoforged/neoforge/common/NeoForge", SELF),
            Map.entry("net/neoforged/bus/api/IEventBus", SELF+"$Bus"));
        var out = new ClassWriter(0);
        new ClassReader(bytes).accept(new ClassRemapper(out, new SimpleRemapper(org.objectweb.asm.Opcodes.ASM9, names)), 0);
        var result = out.toByteArray();
        return defineClass(name, result, 0, result.length);
    }

    private static byte[] read(String name) throws Exception {
        try (var in = CLIENT.getResourceAsStream(name.replace('.', '/') + ".class")) { return in.readAllBytes(); }
    }

    public static void main(String[] args) throws Exception {
        boolean client = args[0].equals("CLIENT");
        assert CLIENT.getResource("igentuman/nc/recipe/RecipeInfo.class") == null;
        assert CLIENT.getResource("igentuman/nr/radiation/storage/NRAttachments.class") == null;
        new su.tactics.tsufixes.TsuFixes();
        MixinBootstrap.init();
        var env = MixinEnvironment.getDefaultEnvironment();
        env.setSide(MixinEnvironment.Side.valueOf(args[0]));
        var transformer = ((MixinSmoke.Service) MixinService.getService()).transformer();
        if (args.length > 1) {
            assert CLIENT.getResource(TARGET.replace('.', '/') + ".class") == null;
            assert CLIENT.getResource("dev/emi/emi/api/EmiPlugin.class") == null;
            net.neoforged.fml.loading.LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
            Mixins.addConfiguration("tsufixes.mixins.json");
            String entry = "su.tactics.tsufixes.TsuFixes";
            assert Arrays.equals(read(entry), transformer.transformClass(env, entry, read(entry)));
            System.out.println("PASS: "+args[0]+" entry without NC/NR/Copycats/EMI");
            return;
        }
        // The FML discovery gate is tested separately against actual class bytes.
        Mixins.addConfiguration("copycats-smoke.json");
        var original = read(TARGET);
        var result = transformer.transformClass(env, TARGET, original);
        assert client != Arrays.equals(original, result);
        if (!client) { System.out.println("PASS: no server Copycats transform"); return; }
        CLIENT.define(HELPER, read(HELPER));
        var target = CLIENT.define(TARGET, result);
        var plugin = target.getConstructor().newInstance();
        var begin = target.getDeclaredMethod("initialize", dev.emi.emi.api.EmiInitRegistry.class);
        var refresh = target.getMethod("refreshItemList");
        var register = target.getMethod("register", Registry.class);
        var filters = new ArrayList<Predicate<Stack>>();
        Registry registry = filters::add;
        for (int join = 1; join <= 3; join++) {
            loaded = false;
            refresh.invoke(null); refresh.invoke(null);
            tick.accept(null);
            assert filters.isEmpty();
            begin.invoke(plugin, (Object)null);
            register.invoke(plugin, registry);
            loaded = true;
            tick.accept(null);
            assert filters.isEmpty() && reloads == 0;
        }
        off = Set.of(0, 27);
        refresh.invoke(null); refresh.invoke(null);
        assert filters.isEmpty();
        CLIENT.level = null; tick.accept(null); assert reloads == 0;
        CLIENT.level = CLIENT; tick.accept(null); assert reloads == 1;
        begin.invoke(plugin, (Object)null);
        off = Set.of(); // re-enable while index construction is in progress
        refresh.invoke(null); tick.accept(null); assert reloads == 1;
        register.invoke(plugin, registry);
        assert filters.size() == 1;
        for (int i = 0; i < 46; i++) assert filters.getFirst().test(new Stack(new Item(i))) == (i == 0 || i == 27);
        assert !filters.getFirst().test(new Stack("unrelated"));
        loaded = true; tick.accept(null); assert reloads == 2;
        filters.clear(); begin.invoke(plugin, (Object)null); register.invoke(plugin, registry);
        loaded = true; refresh.invoke(null); tick.accept(null); tick.accept(null);
        assert filters.isEmpty() && reloads == 2;
        System.out.println("PASS: transformed Copycats, 3 registrations, no stale writes, 45/43/45, coalescing and mid-reload change");
    }
}
