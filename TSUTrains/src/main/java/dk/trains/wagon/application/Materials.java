package dk.trains.wagon.application;

import java.util.Arrays;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.IntUnaryOperator;

/** A read-only quotation. Slots are reserved only once across overlapping ingredients. */
public final class Materials {
    private Materials() {}

    public record Quote(List<Integer> spent, List<Integer> have, boolean ready) {
        public Quote {
            spent = List.copyOf(spent);
            have = List.copyOf(have);
        }
    }

    public static Quote quote(
            int lines,
            int slots,
            IntUnaryOperator quantity,
            int[] supplied,
            IntUnaryOperator stock,
            BiPredicate<Integer, Integer> matches) {
        int[] used = new int[slots], have = new int[lines];
        boolean ready = true;
        for (int i = 0; i < lines; i++) {
            int total = quantity.applyAsInt(i);
            have[i] = Math.min(total, supplied[i]);
            int need = total - have[i];
            for (int j = 0; j < slots; j++) {
                int available = stock.applyAsInt(j) - used[j];
                if (available <= 0 || !matches.test(i, j)) {
                    continue;
                }
                have[i] += available;
                int take = Math.min(available, need);
                used[j] += take;
                need -= take;
            }
            if (need > 0) {
                ready = false;
            }
        }
        return new Quote(
                Arrays.stream(used).boxed().toList(), Arrays.stream(have).boxed().toList(), ready);
    }
}
