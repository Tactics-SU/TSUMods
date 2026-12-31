package dk.trains.wagon.infrastructure;

import com.mojang.serialization.Codec;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;

import dk.trains.readout.presentation.internal.WorkbenchView;
import dk.trains.wagon.domain.SectionPlan;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.Supplier;

/** Four two-bit cargo types followed by one join bit per standard half. */
public record Sections(SectionPlan plan) implements WorkbenchView.LayoutView {
    Sections(int code) {
        this(new SectionPlan(code));
    }

    int code() {
        return plan.code();
    }

    private static final Stock[] QUARTERS = {
        Stock.QUAD, Stock.BOX_QUAD, Stock.GOODS_QUAD, Stock.BATTERY_QUAD
    };
    private static final Stock[] HALVES = {
        Stock.TWIN, Stock.BOX_TWIN, Stock.GOODS_TWIN, Stock.BATTERY_TWIN
    };
    static final int DEFAULT = 0b11_10_01_00;

    static int initial() {
        return Stock.BATTERY.available() ? DEFAULT : 0b00_10_01_00;
    }

    boolean available() {
        for (int i = 0; i < 4; i++) {
            if (!at(i).available()) {
                return false;
            }
        }
        return true;
    }

    static boolean usable(ItemStack stack) {
        var stock = Works.stock(stack);
        if (stock == null || !stock.available()) {
            return false;
        }
        var layout = of(stack);
        return layout == null || layout.available();
    }

    public static final int STEP = Layout.LENGTH / 4;
    static final Supplier<DataComponentType<Integer>> TYPE =
            Livery.TYPES.register(
                    "sections",
                    () ->
                            DataComponentType.<Integer>builder()
                                    .persistent(Codec.intRange(0, 1023))
                                    .networkSynchronized(ByteBufCodecs.VAR_INT)
                                    .build());

    static void init() {}

    public int kind(int i) {
        return plan().kind(i);
    }

    public boolean joined(int half) {
        return plan().joined(half);
    }

    boolean valid() {
        return plan().valid();
    }

    Sections cycle(int i) {
        return new Sections(plan.cycle(i, k -> QUARTERS[k].available()));
    }

    Sections toggle(int half) {
        return new Sections(plan.toggle(half));
    }

    public Stock at(int i) {
        return (joined(i / 2) ? HALVES : QUARTERS)[kind(i)];
    }

    public boolean mixed() {
        return at(0) != at(1) || at(0) != at(2) || at(0) != at(3);
    }

    static boolean eligible(Stock s) {
        return s.bins() > 1 || s.cells() > 1 || Cargo.vessels(s) > 1;
    }

    public static Sections of(ItemStack stack) {
        if (Works.stock(stack) != Stock.GOODS_QUAD) {
            return null;
        }
        var layout = new Sections(stack.getOrDefault(TYPE.get(), -1));
        return layout.valid() && layout.mixed() ? layout : null;
    }

    ItemStack item() {
        if (!mixed()) {
            return at(0).item.get().getDefaultInstance();
        }
        var out = Stock.GOODS_QUAD.item.get().getDefaultInstance();
        out.set(TYPE.get(), code());
        return out;
    }

    static Sections read(
            BlockGetter world, BlockPos start, Direction back, AbstractContraptionEntity entity) {
        int bits = 0;
        var axis = start.relative(back.getClockWise(), Layout.SPEC.renderColumn());
        for (int i = 0; i < 4; i++) {
            int row = i * STEP;
            var p = axis.relative(back, row);
            BlockState state;
            if (entity == null) {
                state = world.getBlockState(p);
            } else {
                var info = entity.getContraption().getBlocks().get(p);
                if (info == null) {
                    return null;
                }
                state = info.state();
            }
            if (!(state.getBlock() instanceof Engine e)
                    || state.getValue(Engine.BACK) != back
                    || Engine.cell(state) != Engine.section(row, 0)) {
                return null;
            }
            int k = 0;
            while (k < 4 && QUARTERS[k] != e.stock && HALVES[k] != e.stock) {
                k++;
            }
            if (k == 4) {
                return null;
            }
            boolean half = HALVES[k] == e.stock;
            if (i % 2 == 1 && half != ((bits & (256 << (i / 2))) != 0)) {
                return null;
            }
            if (half) {
                bits |= 256 << (i / 2);
            }
            bits |= k << (2 * i);
        }
        var result = new Sections(bits);
        return result.valid() ? result : null;
    }

    static String label(int index, int divisions) {
        return divisions == 2 ? (index == 0 ? "1–2" : "3–4") : Integer.toString(index + 1);
    }

    static boolean single(
            BlockGetter world, BlockState body, BlockPos pos, AbstractContraptionEntity entity) {
        if (!eligible(((Engine) body.getBlock()).stock)) {
            return false;
        }
        var sections = read(world, Engine.origin(body, pos), body.getValue(Engine.BACK), entity);
        return sections != null && sections.mixed();
    }

    boolean loaded(BlockGetter level, BlockPos start, Direction back) {
        var axis = start.relative(back.getClockWise(), Layout.CENTER).above();
        for (int i = 0; i < 4; i += joined(i / 2) ? 2 : 1) {
            var be = level.getBlockEntity(axis.relative(back, i * STEP + 2));
            int n = joined(i / 2) ? 2 : 4;
            boolean empty =
                    switch (kind(i)) {
                        case 0 ->
                                be instanceof Vessel.Tank t
                                        && t.getBlockState().getValue(Vessel.COUNT) == n
                                        && t.getTankInventory().getFluidAmount() == 0;
                        case 1 ->
                                be instanceof Bin.Store b
                                        && b.getBlockState().getValue(Bin.COUNT) == n
                                        && b.load.getStackInSlot(0).isEmpty();
                        case 2 ->
                                be instanceof Goods.Store g
                                        && g.getBlockState().getValue(Bin.COUNT) == n
                                        && g.load.groups() == 0;
                        default ->
                                be instanceof Battery.Store c
                                        && c.getBlockState().getValue(Battery.COUNT) == n
                                        && c.storedEnergy() == 0;
                    };
            if (!empty) {
                return true;
            }
        }
        return false;
    }
}
