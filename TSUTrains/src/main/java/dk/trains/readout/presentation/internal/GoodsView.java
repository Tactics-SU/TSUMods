package dk.trains.readout.presentation.internal;

/**
 * Synchronized goods menu. Section and slot indices are zero-based. Layout changes are client-only.
 */
public interface GoodsView {
    int SORT = 32;

    int section();

    int sectionCount();

    int sectionSize();

    int totalSlots();

    int revision();

    int limit(int section);

    int groups(int section);

    int maxGroups(int section);

    String label(int section);

    boolean isPadding(int section, int slot);

    void hideCargoSlot(int id);

    void position(int id, int x, int y);
}
