package dk.trains.wagon.domain;

import java.util.HashMap;
import java.util.Map;

/** An old body offsets only identical ingredients. Unused credit expires with this calculation. */
public final class AssemblyCredit {
    private final Map<Integer, Integer> remaining = new HashMap<>();

    public void add(int ingredientId, int count) {
        remaining.merge(ingredientId, count, Math::addExact);
    }

    public int charge(int ingredientId, int count) {
        int available = remaining.getOrDefault(ingredientId, 0);
        int covered = Math.min(count, available);
        remaining.put(ingredientId, available - covered);
        return count - covered;
    }
}
