package su.tactics.tsubiters.waves;

import java.util.List;
import su.tactics.tsubiters.NavigationConfig;

public final class RaidBreachCostOffline {
    private static void check(boolean ok, String label) { if (!ok) throw new AssertionError(label); }

    public static void main(String[] args) {
        var cost = new RaidBreachCost(2, List.of());
        float[] hardness = {0, .5f, .51f, 1.5f, 2, 5, 50, -1, Float.NaN, Float.POSITIVE_INFINITY, Float.MAX_VALUE};
        int[] hp = {4, 4, 8, 12, 16, 40, 400, 0, 0, 0, 0};
        for (int i = 0; i < hardness.length; i++) check(cost.hp("test:block", hardness[i]) == hp[i], "hardness " + hardness[i]);
        check(NavigationConfig.raidBreachCost().hp("minecraft:obsidian", 50) == 400, "unloaded server config uses the approved default");
        var tuned = new RaidBreachCost(3, List.of("test:block=2", "minecraft:bedrock=1"));
        check(tuned.hp("test:block", 5) == 8 && tuned.hp("other:block", 5) == 60, "exact override");
        check(tuned.hp("minecraft:bedrock", -1) == 0, "override cannot break bedrock");
        for (String s : List.of("missing=4", "test:block=-1", "test:block=0", "test:block=536870912", "#test:walls=4"))
            check(!RaidBreachCost.validEntry(s), "invalid override " + s);
        var hit = new RaidSiteHit(new Object(), null, cost.hp("minecraft:obsidian", 50));
        int[] removed = {0};
        class Actor implements RaidSiteHit.Access<Object> {
            boolean canHit = true;
            public Object inspect() { return this; }
            public boolean canDestroy(Object state) { return canHit; }
            public boolean beforeRemove(Object state) { return true; }
            public boolean removeConfirmed() { removed[0]++; return true; }
        }
        var a = new Actor(); var b = new Actor();
        for (int i = 0; i < 99; ++i) check(hit.strike(i % 2 == 0 ? a : b), "shared bite");
        a.canHit = false;
        check(!hit.strike(a) && hit.remainingBites() == 1 && removed[0] == 0, "no credit for refusal");
        check(hit.strike(b) && hit.remainingBites() == 0 && !hit.strike(b) && removed[0] == 1, "single removal");
        check(RaidBreachCost.ticks(100, 1, 5, 20) == 1985, "no timeout discount");
        check(RaidBreachCost.ticks(4, 2, 5, 20) == 25, "two contacts");
        check(RaidBreachCost.bypass(true, 12, 4, .2, 65), "walk around brick");
        check(!RaidBreachCost.bypass(true, 12, 4, .2, 5), "finish nearly open brick");
        check(!RaidBreachCost.bypass(false, 4, 4, .2, 1985), "partial path");
        long front = RaidBreachCost.ticks(3, 2, 5, 20);
        long head = RaidBreachCost.ticks(3, 1, 5, 20);
        check(!RaidBreachCost.bypass(true, 14, 4, .2, front), "the single front cell would be quicker");
        check(RaidBreachCost.bypass(true, 14, 4, .2, front + head), "both layers of the passage make the bypass faster");
        System.out.println("RaidBreachCostOffline PASS");
    }
}
