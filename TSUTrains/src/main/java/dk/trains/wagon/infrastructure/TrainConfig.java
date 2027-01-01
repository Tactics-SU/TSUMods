package dk.trains.wagon.infrastructure;

import dk.trains.wagon.domain.Capacity;

import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Server settings are synchronized by NeoForge. Never use a live limit to decode saved cargo. */
final class TrainConfig {
    static final int MAX_FLUID = 1_000_000_000,
            MAX_BULK = 10_000_000,
            MAX_SLOTS = 4096,
            MAX_ENERGY = 2_000_000_000;
    private static final ModConfigSpec SPEC;
    private static final ModConfigSpec.BooleanValue DEBUG;
    private static final ModConfigSpec.IntValue FLUID,
            BULK,
            SLOTS,
            ENERGY,
            TRANSFER,
            RANGE,
            REFRESH;
    private static final ModConfigSpec.DoubleValue COVERAGE, IDLE;

    static {
        var b = new ModConfigSpec.Builder();
        DEBUG = b.comment("Журнал пересчёта грузовых хранилищ вагонов.").define("debugLogging", false);
        b.comment(
                        "Ёмкость целого вагона для всех кузовов. Для двух и четырёх секций делится"
                                + " поровну.",
                        "Значения округляются вниз до кратного 4. После перезапуска мира излишки"
                                + " можно только выгружать.")
                .push("capacity");
        FLUID =
                b.comment("Цистерна, мБ. 1000 мБ = 1 ведро.")
                        .worldRestart()
                        .defineInRange("fluidMb", Vessel.TOTAL, 4, MAX_FLUID);
        BULK =
                b.comment("Хранилище, предметов одного вида.")
                        .worldRestart()
                        .defineInRange("bulkItems", Bin.TOTAL, 4, MAX_BULK);
        SLOTS =
                b.comment(
                                "Товарный вагон, слотов. Большие значения увеличивают нагрузку при"
                                        + " открытии меню.")
                        .worldRestart()
                        .defineInRange("goodsSlots", Goods.TOTAL, 4, MAX_SLOTS);
        ENERGY =
                b.comment("Энергетический вагон, FE.")
                        .worldRestart()
                        .defineInRange("energyFe", Battery.TOTAL, 4, MAX_ENERGY);
        b.pop().push("cargo");
        RANGE =
                b.comment("Расстояние до вагона, при котором закрывается меню груза, в блоках.")
                        .defineInRange("menuDistance", 8, 1, 64);
        TRANSFER =
                b.comment(
                                "Максимум FE за одну операцию зарядки или разрядки. 0 — без"
                                        + " дополнительного ограничения.")
                        .defineInRange("fePerOperation", 0, 0, MAX_ENERGY);
        b.pop().push("workbench");
        COVERAGE =
                b.comment("Площадь окраски одним красителем в квадратных блоках.")
                        .defineInRange("areaPerDye", 1.0, 0.25, 1000.0);
        REFRESH =
                b.comment(
                                "Интервал обновления остатков проводной МЭ-сети в меню, в тиках."
                                        + " При сборке остатки проверяются сразу.")
                        .defineInRange("meRefreshTicks", 10, 1, 200);
        IDLE =
                b.comment(
                                "Расход всего подключённого станка, AE за тик. Один канал."
                                        + " Перезапустите мир после изменения.")
                        .worldRestart()
                        .defineInRange("meIdleAe", 1.0, 0.0, 1000.0);
        b.pop();
        SPEC = b.build();
    }

    static void register(ModContainer mod) {
        mod.registerConfig(ModConfig.Type.SERVER, SPEC);
    }

    private static int whole(ModConfigSpec.IntValue setting, int fallback) {
        return SPEC.isLoaded() ? Capacity.whole(setting.getAsInt()) : fallback;
    }

    static boolean debugLogging() {
        return SPEC.isLoaded() && DEBUG.getAsBoolean();
    }

    static int fluid() {
        return whole(FLUID, Vessel.TOTAL);
    }

    static int bulk() {
        return whole(BULK, Bin.TOTAL);
    }

    static int slots() {
        return whole(SLOTS, Goods.TOTAL);
    }

    static int energy() {
        return whole(ENERGY, Battery.TOTAL);
    }

    static int reachSquared() {
        int r = RANGE.getAsInt();
        return r * r;
    }

    static int transfer(int requested) {
        int cap = TRANSFER.getAsInt();
        return cap == 0 ? requested : Math.min(cap, requested);
    }

    static long paintMicros() {
        return Math.round(COVERAGE.getAsDouble() * 1_000_000);
    }

    static int refresh() {
        return REFRESH.getAsInt();
    }

    static double idle() {
        return SPEC.isLoaded() ? IDLE.getAsDouble() : 1.0;
    }
}
