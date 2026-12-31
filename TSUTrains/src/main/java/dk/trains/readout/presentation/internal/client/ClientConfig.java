package dk.trains.readout.presentation.internal.client;

import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

public final class ClientConfig {
    private static final ModConfigSpec SPEC;
    private static final ModConfigSpec.EnumValue<GoodsScreen.Size> GOODS_SIZE;

    static {
        var builder = new ModConfigSpec.Builder();
        GOODS_SIZE =
                builder.comment(
                                "Preferred goods wagon inventory grid. Smaller windows use a"
                                        + " temporary fallback.")
                        .defineEnum("goodsInventorySize", GoodsScreen.Size.M);
        SPEC = builder.build();
    }

    public static void register(ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, SPEC);
    }

    static GoodsScreen.Size goodsSize() {
        return GOODS_SIZE.get();
    }

    public static void selectGoodsSize(GoodsScreen.Size size) {
        if (size == GOODS_SIZE.get()) {
            return;
        }
        GOODS_SIZE.set(size);
        GOODS_SIZE.save();
    }
}
