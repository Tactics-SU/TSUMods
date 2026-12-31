package dk.trains.readout.presentation.internal.client;

import net.minecraft.world.item.DyeColor;

public final class TrainColors {
    private TrainColors() {}

    private static final int[] RGB = {
        0xeeeeea, 0xf57b19, 0xbf4dc0, 0x44b3eb, 0xffcf33, 0x87ca2e, 0xff91b2, 0x525762, 0xabb1b3,
        0x13818d, 0x7735b0, 0x3945ae, 0x865631, 0x53752e, 0xc83532, 0x22242b
    };

    public static int rgb(int zone, DyeColor color) {
        int rgb =
                zone == 2 && color == DyeColor.WHITE
                        ? 0xefd6c4
                        : zone == 3 && color == DyeColor.LIGHT_GRAY ? 0x979fa6 : RGB[color.getId()];
        return 0xff000000 | rgb;
    }
}
