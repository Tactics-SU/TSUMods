package dk.trains.readout.presentation.internal;

import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.crafting.SizedIngredient;

import java.util.List;

/** Workbench state and stable button IDs. Reading a preview never consumes supplies. */
public interface WorkbenchView {
    public static final int MIX = 108, CHANGE = 109, JOIN = 113, SLOPE = 117, FLAT = 118;
    public static final int BUILD = 100, RESET = 101, PRESET = 102, ME = 107;

    public enum Status {
        NONE,
        UNAVAILABLE,
        TERMINAL,
        POWER,
        OFFLINE,
        FULL,
        PARTIAL,
        EMPTY,
        DONE,
        ENOUGH,
        SAME
    }

    interface Vehicle {
        String id();

        int ordinal();

        boolean available();

        boolean cargo();

        int channels();
    }

    interface LayoutView {
        int kind(int index);

        boolean joined(int half);

        boolean mixed();
    }

    interface Paint {
        DyeColor color(int zone);
    }

    interface Estimate {
        List<SizedIngredient> parts();

        List<Integer> have();

        boolean ready();
    }

    Vehicle selected();

    List<? extends List<? extends Vehicle>> groups();

    boolean straight();

    boolean configurable();

    boolean fresh();

    boolean wireless();

    Paint paint();

    /** Null for a single-purpose vehicle. */
    LayoutView layout();

    /** Only valid for a modular vehicle. Returns a new icon for section 0 through 3. */
    ItemStack sectionIcon(int section);

    int wholeButton(int kind);

    int paletteCount();

    DyeColor preset(int index, int channel);

    Estimate preview();

    Status status();

    boolean wired();

    int wiredCount(int index);
}
