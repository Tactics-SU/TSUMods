package su.tactics.tsubiters.waves;

/** Series-local HP and identity. World access is synchronous on the owning server thread. */
final class RaidSiteHit {
    static final int DAMAGE = 4;
    private final Object block, entity;
    private int hp;
    private boolean destroyed, invalidated, inStrike;

    RaidSiteHit(Object block, Object entity, int hp) {
        this.block = block;
        this.entity = entity;
        this.hp = hp;
    }

    int remainingBites() { return retired() ? 0 : 1 + (hp - 1) / DAMAGE; }
    boolean destroyed() { return destroyed; }
    boolean retired() { return destroyed || invalidated; }

    /** Call only on a known loaded cell. State properties are not the block's identity. */
    boolean matches(Object currentBlock, Object currentEntity) {
        if (retired()) return false;
        if (block != currentBlock || entity != currentEntity) invalidated = true;
        return !invalidated;
    }

    interface Access<S> {
        /** Current state after all non-event gates, or null if no physical hit is authorized. */
        S inspect();
        boolean canDestroy(S state);
        boolean beforeRemove(S state);
        boolean removeConfirmed();
    }

    <S> boolean strike(Access<S> access) {
        if (retired() || inStrike) return false;
        inStrike = true;
        try {
            S state = permitted(access);
            if (state == null) return false;
            if (hp > DAMAGE) {
                hp -= DAMAGE;
                return true;
            }
            // Vetoes and failed removal leave the last hit uncommitted. The callback can change
            // anything, including world state, the actor's order and the list of protection mods.
            if (!access.beforeRemove(state) || permitted(access) == null) return false;
            // Once the native operation is entered, never retry it on this registration: it
            // can have run drops or replaced the cell even if a clean removal isn't confirmed.
            invalidated = true;
            if (!access.removeConfirmed()) return false;
            destroyed = true;
            hp = 0;
            return true;
        } finally {
            inStrike = false;
        }
    }

    private static <S> S permitted(Access<S> access) {
        S state = access.inspect();
        // canEntityDestroy is itself mod code. Do not apply a permission granted for another state.
        return state != null && access.canDestroy(state) && access.inspect() == state ? state : null;
    }
}
