package su.tactics.retrogen;

/** The complete set of optional site guards. It carries no authority over scope, rules,
 * hosts, budget, progress or ledger states. The shorthand is never a separate mode. */
record SiteMode(boolean ignoreClaims, boolean ignoreStructures, boolean ignoreWaystones) {
    static final SiteMode NONE = new SiteMode(false,false,false);
    static SiteMode claimsOnly(boolean ignore) { return new SiteMode(ignore,false,false); }

    enum Flag {
        CLAIMS("--ignore-claims",claimsOnly(true)),
        STRUCTURES("--ignore-structures",new SiteMode(false,true,false)),
        WAYSTONES("--ignore-waystones",new SiteMode(false,false,true)),
        ALL("--ignore-site-protections",new SiteMode(true,true,true));
        final String token;
        final SiteMode adds;
        Flag(String token, SiteMode adds) { this.token=token; this.adds=adds; }
        static Flag find(String token) {
            for (var f:values()) if (f.token.equals(token)) return f;
            return null;
        }
    }

    boolean overlaps(SiteMode adds) {
        return ignoreClaims && adds.ignoreClaims || ignoreStructures && adds.ignoreStructures || ignoreWaystones && adds.ignoreWaystones;
    }
    SiteMode with(Flag f,SiteMode adds) {
        if (overlaps(adds))
            throw new IllegalArgumentException("Repeated or overlapping site option: "+f.token);
        return new SiteMode(ignoreClaims || adds.ignoreClaims, ignoreStructures || adds.ignoreStructures, ignoreWaystones || adds.ignoreWaystones);
    }
    /** Canonical v3 wire order and spelling. Do not filter persistent fields. */
    String fields() {
        return "ignoreClaims="+ignoreClaims+" ignoreStructures="+ignoreStructures+" ignoreWaystones="+ignoreWaystones;
    }
    String describe(boolean forceExisting) { return SiteCapabilities.ALL.describe(this,forceExisting); }
}
