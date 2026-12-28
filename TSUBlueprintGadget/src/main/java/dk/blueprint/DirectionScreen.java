package dk.blueprint;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** Both pencil editors resolve horizontal actions against the same camera heading. */
abstract class DirectionScreen extends Screen {
    Direction forward;
    boolean looking;

    DirectionScreen(Component title) {
        super(title);
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        looking = false;
        forward = CopyBounds.forward(minecraft.player.getYRot(), null);
    }

    Direction face(int row) {
        return switch (row) {
            case 0 -> forward.getCounterClockWise();
            case 1 -> forward.getClockWise();
            case 2 -> forward;
            case 3 -> forward.getOpposite();
            case 4 -> Direction.UP;
            default -> Direction.DOWN;
        };
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 1) {
            looking = true;
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (button == 1) looking = false;
        return super.mouseReleased(x, y, button);
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (button != 1 || !looking) return super.mouseDragged(x, y, button, dx, dy);
        var p = minecraft.player;
        p.setYRot(p.getYRot() + (float)dx * .5f);
        p.setXRot(Mth.clamp(p.getXRot() + (float)dy * .5f, -90, 90));
        return true;
    }
}
