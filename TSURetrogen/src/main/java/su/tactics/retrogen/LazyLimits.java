package su.tactics.retrogen;

/** Server launch properties, e.g. -Dtsuretrogen.lazy.intervalTicks=40. Validated at
 * preview/start/resume; an invalid setting never enables an unlimited fallback. */
record LazyLimits(int queue, int scanPerTick, int intervalTicks, int maxMspt, int backoffTicks, int budgetMicros, int maxChanges) {
    static LazyLimits read() {
        return new LazyLimits(setting("queue",16,1,256),setting("scanPerTick",32,1,512),setting("intervalTicks",20,1,1200),
                setting("maxMspt",45,1,250),setting("backoffTicks",100,1,7200),setting("budgetMicros",4000,100,50000),
                setting("maxChanges",4096,1,65536));
    }
    LazyLimits approvedCap(int cap) {
        return new LazyLimits(queue,scanPerTick,intervalTicks,maxMspt,backoffTicks,budgetMicros,Math.min(cap,maxChanges));
    }
    private static int setting(String key,int fallback,int min,int max) {
        String name="tsuretrogen.lazy."+key; int n;
        try { n=Integer.parseInt(System.getProperty(name,Integer.toString(fallback))); }
        catch(NumberFormatException e) { throw new IllegalArgumentException(name+" requires an integer",e); }
        if(n<min || n>max) throw new IllegalArgumentException(name+" must be "+min+".."+max); return n;
    }
}
