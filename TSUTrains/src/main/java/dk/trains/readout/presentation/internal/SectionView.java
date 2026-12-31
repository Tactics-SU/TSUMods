package dk.trains.readout.presentation.internal;

import net.neoforged.neoforge.fluids.FluidStack;

/** Current synchronized menu values. Indices run from zero to sectionCount() exclusive. */
public interface SectionView {
    int sectionCount();

    int selectedSection();

    String label(int index);

    int capacity(int index);

    int amount(int index);

    interface Tanks extends SectionView {
        /** Borrowed for rendering only. Do not retain or modify. */
        FluidStack fluid(int index);

        default int amount(int index) {
            return fluid(index).getAmount();
        }
    }
}
