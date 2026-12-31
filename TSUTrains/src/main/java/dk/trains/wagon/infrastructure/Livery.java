package dk.trains.wagon.infrastructure;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dk.trains.readout.presentation.internal.WorkbenchView;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

public record Livery(
        DyeColor body, DyeColor stripe, DyeColor background, DyeColor roof, DyeColor upholstery)
        implements WorkbenchView.Paint {
    public static final Livery FACTORY =
            new Livery(
                    DyeColor.CYAN,
                    DyeColor.ORANGE,
                    DyeColor.WHITE,
                    DyeColor.LIGHT_GRAY,
                    DyeColor.CYAN);
    static final Codec<Livery> CODEC =
            RecordCodecBuilder.create(
                    b ->
                            b.group(
                                            DyeColor.CODEC.fieldOf("body").forGetter(Livery::body),
                                            DyeColor.CODEC
                                                    .fieldOf("stripe")
                                                    .forGetter(Livery::stripe),
                                            DyeColor.CODEC
                                                    .fieldOf("background")
                                                    .forGetter(Livery::background),
                                            DyeColor.CODEC
                                                    .optionalFieldOf("roof", FACTORY.roof)
                                                    .forGetter(Livery::roof),
                                            DyeColor.CODEC
                                                    .optionalFieldOf(
                                                            "upholstery", FACTORY.upholstery)
                                                    .forGetter(Livery::upholstery))
                                    .apply(b, Livery::new));
    static final DeferredRegister<DataComponentType<?>> TYPES =
            DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, "tsutrains");
    static final Supplier<DataComponentType<Livery>> TYPE =
            TYPES.register(
                    "livery",
                    () ->
                            DataComponentType.<Livery>builder()
                                    .persistent(CODEC)
                                    .networkSynchronized(ByteBufCodecs.fromCodec(CODEC))
                                    .build());

    public static Livery of(ItemStack stack) {
        return stack.getOrDefault(TYPE.get(), FACTORY);
    }

    ItemStack apply(ItemStack stack) {
        if (equals(FACTORY)) {
            stack.remove(TYPE.get());
        } else {
            stack.set(TYPE.get(), this);
        }
        return stack;
    }

    public static int channels(Stock s) {
        return s.tanker() ? 3 : (s.freight() || s.battery()) ? 4 : 5;
    }

    public DyeColor color(int zone) {
        return switch (zone) {
            case 0 -> body;
            case 1 -> stripe;
            case 2 -> background;
            case 3 -> roof;
            case 4 -> upholstery;
            default -> throw new IllegalArgumentException("Invalid colour channel");
        };
    }

    Livery with(int i, DyeColor d) {
        return new Livery(
                i == 0 ? d : body,
                i == 1 ? d : stripe,
                i == 2 ? d : background,
                i == 3 ? d : roof,
                i == 4 ? d : upholstery);
    }

    // Repeat the five indices in existing mesh anchors. No extra block entities,
    // global maps or combinatorial state properties. All anchors travel with Create.
    int index(int row) {
        return Layout.SPEC.paintOrder().indexOf(color(row % 5).getName());
    }

    public static DyeColor read(
            BlockGetter world,
            BlockPos start,
            Direction back,
            Engine engine,
            int row,
            int channel) {
        int target = row - row % 5 + channel;
        var pos =
                start.relative(back, target)
                        .relative(back.getClockWise(), Layout.SPEC.renderColumn());
        var anchor = world.getBlockState(pos);
        if (!(anchor.getBlock() instanceof Engine panel)
                || panel.stock != engine.stock
                || anchor.getValue(Engine.BACK) != back
                || Engine.cell(anchor) != Engine.section(target, 0)) {
            return FACTORY.color(channel);
        }
        int part = anchor.getOptionalValue(Engine.PART).orElse(0);
        int index =
                CargoEngine.straight(anchor)
                        ? anchor.getValue(CargoEngine.COLOR)
                        : part < Engine.PAINT_BASE
                                ? 0
                                : 1 + (part - Engine.PAINT_BASE) / Layout.LENGTH;
        return DyeColor.byName(Layout.SPEC.paintOrder().get(index), DyeColor.CYAN);
    }

    static Livery recover(BlockGetter world, BlockPos start, Direction back, Engine engine) {
        Livery l = FACTORY;
        for (int i = 0; i < 5; i++) {
            l = l.with(i, read(world, start, back, engine, 0, i));
        }
        return l;
    }
}
