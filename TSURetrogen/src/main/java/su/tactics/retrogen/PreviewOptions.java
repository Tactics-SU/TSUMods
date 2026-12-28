package su.tactics.retrogen;

/** Options are accepted only at preview, never at confirmation. */
record PreviewOptions(String rule, boolean forceExisting, SiteMode sites, boolean debug) {
    static final String DEBUG="--debug";
    static final String IGNORE = "--ignore-claims";
    PreviewOptions(String rule, boolean forceExisting, boolean ignoreClaims) {
        this(rule,forceExisting,SiteMode.claimsOnly(ignoreClaims),false);
    }
    public boolean ignoreClaims() { return sites.ignoreClaims(); }
    static String mode(boolean ignore) { return SiteMode.claimsOnly(ignore).describe(false); }

    static PreviewOptions parse(String selection) { return parse(selection,SiteCapabilities.ALL); }
    static PreviewOptions parse(String selection,SiteCapabilities capabilities) {
        String rule = null;
        boolean force = false, debug = false;
        SiteMode sites = SiteMode.NONE;
        if (selection != null && !selection.isBlank()) {
            String[] args = selection.strip().split("\\s+");
            for (int i = 0; i < args.length; i++) {
                String token=args[i];
                var site=SiteMode.Flag.find(token);
                if (site!=null) sites=capabilities.add(sites,site);
                else if (token.equals(DEBUG)) {
                    if (debug) throw new IllegalArgumentException("Repeated --debug");
                    debug=true;
                } else if (token.equals("--force-existing")) {
                    if (force || rule == null) throw new IllegalArgumentException("--force-existing requires one explicit rule and cannot be repeated");
                    force = true;
                } else {
                    if (i != 0 || token.startsWith("--")) throw new IllegalArgumentException("Unexpected preview argument: "+token);
                    rule = Guard.ruleId(token).toString();
                }
            }
        }
        return new PreviewOptions(rule, force, sites, debug);
    }
}
