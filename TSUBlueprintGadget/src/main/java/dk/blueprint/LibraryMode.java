package dk.blueprint;

import net.minecraft.world.InteractionHand;

/** Значения 0 и 1 задаёт Template Manager. Идентификаторы протокола не зависят от ordinal(). */
enum LibraryMode {
    WRITE_TEMPLATE(0),
    READ_TEMPLATE(1),
    MAIN_HAND(2),
    OFF_HAND(3);

    final int id;

    LibraryMode(int id) {
        this.id = id;
    }

    static LibraryMode fromId(int id) {
        for (var mode : values()) if (mode.id == id) return mode;
        throw new IllegalArgumentException("Invalid library mode " + id);
    }

    static LibraryMode forHand(InteractionHand hand) {
        return hand == InteractionHand.MAIN_HAND ? MAIN_HAND : OFF_HAND;
    }

    boolean handheld() {
        return this == MAIN_HAND || this == OFF_HAND;
    }

    InteractionHand hand() {
        return switch (this) {
            case MAIN_HAND -> InteractionHand.MAIN_HAND;
            case OFF_HAND -> InteractionHand.OFF_HAND;
            default -> throw new IllegalStateException("Template Manager has no hand");
        };
    }
}
