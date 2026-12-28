package dk.blueprint;

import com.direwolf20.buildinggadgets2.api.gadgets.GadgetModes;
import com.direwolf20.buildinggadgets2.api.gadgets.GadgetTarget;
import com.direwolf20.buildinggadgets2.setup.BG2DataComponents;
import com.direwolf20.buildinggadgets2.setup.Registration;
import com.direwolf20.buildinggadgets2.util.modes.BaseMode;
import com.direwolf20.buildinggadgets2.util.modes.Surface;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** Фигуры BG2 доступны только нашему предмету. Общий реестр Copy-Paste не меняем. */
public final class Construction {
    private static final String LAST = "blueprint_last_build";
    private static final String EXCHANGE = "blueprint_last_exchange";
    private static final String PREFIX = "exchange/";
    private static final String DEFAULT = new Surface(false).getId().toString();

    private Construction() {}

    // BG2 при каждом запросе сортирует и копирует набор. Снимаем его после регистрации
    // режимов при первом использовании гаджета, чтобы не сортировать на каждом кадре.
    private static final class Shapes {
        private static final List<String> ORDER = List.of("surface", "vertical_column", "horizontal_row",
                "grid", "vertical_wall", "horizontal_wall", "stairs", "build_to_me");
        static final Shapes BUILD = new Shapes(GadgetTarget.BUILDING);
        static final Shapes EXCHANGE = new Shapes(GadgetTarget.EXCHANGING);
        final Map<String, BaseMode> byId;
        final List<BaseMode> ordered;

        Shapes(GadgetTarget target) {
            byId = GadgetModes.INSTANCE.getModesForGadget(target).stream()
                    .collect(Collectors.toUnmodifiableMap(m -> m.getId().toString(), Function.identity()));
            ordered = byId.values().stream()
                    .sorted(Comparator.comparingInt(m -> ORDER.indexOf(m.getId().getPath()))).toList();
        }
    }

    private static Shapes registry(boolean exchange) {
        return exchange ? Shapes.EXCHANGE : Shapes.BUILD;
    }

    static BaseMode lookup(boolean exchange, String id) {
        return registry(exchange).byId.get(id);
    }

    static List<BaseMode> shapes(boolean exchange) {
        return registry(exchange).ordered;
    }

    private static BaseMode shape(String id) {
        if (id.isEmpty()) return null;
        return id.startsWith(PREFIX) ? lookup(true, id.substring(PREFIX.length())) : lookup(false, id);
    }

    public static BaseMode current(ItemStack stack) {
        if (!(stack.getItem() instanceof Blueprint.Gadget)) return null;
        return shape(stack.getOrDefault(BG2DataComponents.GADGET_MODE, ""));
    }

    public static void remember(ItemStack stack, BaseMode mode) {
        if (!(stack.getItem() instanceof Blueprint.Gadget)) return;
        // BG2 также переключает режим напрямую через ModeSwitchPayload.
        if (!(mode instanceof com.direwolf20.buildinggadgets2.util.modes.Paste)) GadgetCopy.restore(stack);
        if (mode instanceof com.direwolf20.buildinggadgets2.util.modes.Copy) GadgetCopy.copying(stack);
        String id = mode.getId().toString();
        if (lookup(mode.isExchanging, id) == null) return;
        if (mode.isExchanging) {
            // У обеих поверхностей один id BG2. Префикс остаётся только на стеке TSU.
            stack.set(BG2DataComponents.GADGET_MODE, PREFIX + id);
        }
        CustomData.update(DataComponents.CUSTOM_DATA, stack,
                tag -> tag.putString(mode.isExchanging ? EXCHANGE : LAST, id));
    }

    public static BaseMode lastShape(ItemStack stack) {
        return lastShape(stack, false);
    }

    static BaseMode lastShape(ItemStack stack, boolean exchange) {
        var modes = registry(exchange).byId;
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        String id = tag.getString(exchange ? EXCHANGE : LAST);
        if (!exchange && id.isEmpty()) id = tag.getString("blueprint_last_shape");
        return modes.getOrDefault(id, modes.get(DEFAULT));
    }

    public static Item displayItem(ItemStack stack) {
        var mode = current(stack);
        if (mode == null) return stack.getItem();
        return mode.isExchanging ? Registration.Exchanging_Gadget.get() : Registration.Building_Gadget.get();
    }
}
