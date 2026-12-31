package dk.trains.wagon.infrastructure;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;

// Local cells are shared between the placed body, Create's virtual world and the moving light map.
public final class TrainLights {
    // Sample above the roof so our own lamps and the carriage itself cannot trigger the switch.
    public static boolean dark(Level world, BlockPos sensor, boolean lit) {
        // ClientLevel does not refresh Level.getSkyDarken() as time advances.
        // Match the server's daylight calculation without mutating the client level.
        float sun = Mth.clamp(.5f + 2 * Mth.cos(world.getTimeOfDay(1) * Mth.TWO_PI), 0, 1);
        float clear =
                (1 - world.getRainLevel(1) * 5 / 16) * (1 - world.getThunderLevel(1) * 5 / 16);
        int sky = world.getBrightness(LightLayer.SKY, sensor) - (int) (11 * (1 - sun * clear));
        return sky <= (lit ? 10 : 8);
    }

    public static int power(Stock stock, int cell) {
        if (!stock.lowRoofSeries()) {
            return 0;
        }
        int row = cell % Layout.AREA / Layout.WIDTH, y = cell / Layout.AREA;
        int side = Math.abs(cell % Layout.WIDTH - Layout.CENTER);
        if (stock.powered() && row == 0) {
            // The long nose of the rear-cab diesel only has floor cells at its tip.
            if (stock == Stock.DIESEL
                    ? y == 0 && side == 1
                    : y == 1 && side == (stock == Stock.TRAM ? 2 : 1)) {
                return 15;
            }
            if (stock == Stock.FRONT_DIESEL && y == 4 && side == 0) {
                return 14;
            }
        }
        if (y == 1 && side == 2 && (row == 19 || row == 0 && stock == Stock.COACH)) {
            return 8;
        }
        if (stock == Stock.DIESEL && y == 4 && row == 14 && side == 2) {
            return 12;
        }
        if (y != 4 || side != 0) {
            return 0;
        }
        if (stock == Stock.DIESEL && row == 16 || stock == Stock.FRONT_DIESEL && row == 3) {
            return 12;
        }
        if (stock.passenger()
                && (row == 1
                        || row == 10
                        || row == 13
                        || row == 16
                        || row == 18
                        || (stock == Stock.TRAM ? row == 5 || row == 8 : row == 4 || row == 7))) {
            return 14;
        }
        return 0;
    }
}
