import dk.trains.readout.domain.FillBar;
import dk.trains.wagon.application.Materials;
import dk.trains.wagon.domain.Capacity;
import dk.trains.wagon.domain.Occupancy;
import dk.trains.wagon.domain.SectionPlan;

import java.util.Random;

public class DomainCheck {
    public static void main(String[] args) {
        int valid = 0;
        for (int code = 0; code < 1024; code++) {
            var plan = new SectionPlan(code);
            if (!plan.valid()) {
                continue;
            }
            valid++;
            for (int i = 0; i < 4; i++) {
                var changed = plan.cycle(i, k -> k != 3);
                assert changed.valid() && changed.kind(i) != 3 && !changed.joined(i / 2);
                for (int j = 0; j < 4; j++) {
                    if (i != j) {
                        assert changed.kind(j) == plan.kind(j);
                    }
                }
                var toggle = plan.toggle(i / 2);
                assert toggle.valid() && toggle.toggle(i / 2).equals(plan);
            }
        }
        assert valid == 400;
        assert Capacity.intake(100, 120, 10) == 0;
        assert Capacity.intake(100, 99, Integer.MAX_VALUE) == 1;
        assert FillBar.gauge(Integer.MAX_VALUE, 4, 46) == 46;
        for (int n : new int[] {1, 4, 27, 160, 216, 864, 4096}) {
            var occupancy = new Occupancy(n);
            double[] fractions = new double[n];
            var r = new Random(31);
            for (int step = 0; step < 5000; step++) {
                int slot = r.nextInt(n), max = r.nextInt(64) + 1, count = r.nextInt(max + 1);
                occupancy.update(slot, count, max);
                fractions[slot] = (double) count / max;
                int occupied = 0;
                double total = 0;
                for (double v : fractions) {
                    total += v;
                    if (v > 0) {
                        occupied++;
                    }
                }
                assert occupancy.occupied() == occupied;
                assert occupancy.groups(n, 32) == (int) Math.ceil(total * 32 / n - 1e-10);
            }
        }
        var credit = new dk.trains.wagon.domain.AssemblyCredit();
        credit.add(2, 4);
        credit.add(2, 5);
        assert credit.charge(1, 3) == 3;
        assert credit.charge(2, 6) == 0;
        assert credit.charge(2, 6) == 3;
        assert credit.charge(2, 6) == 6;
        var source = new java.util.ArrayList<>(java.util.List.of(3));
        var snapshot = new Materials.Quote(source, source, true);
        source.clear();
        assert snapshot.spent().getFirst() == 3 && snapshot.have().getFirst() == 3;
        var quote = Materials.quote(2, 1, i -> 10, new int[] {3, 0}, j -> 16, (i, j) -> true);
        assert !quote.ready() && quote.spent().get(0) == 16 && quote.have().get(1) == 9;
        System.out.println("400 layouts, 35000 inventory updates, overflow and reservations OK");
    }
}
