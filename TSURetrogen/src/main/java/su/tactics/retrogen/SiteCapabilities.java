package su.tactics.retrogen;

import java.util.Arrays;
import java.util.List;
import java.util.StringJoiner;
import net.neoforged.fml.ModList;

/** Presence is not API health. An installed but broken guard must still be checked. */
record SiteCapabilities(boolean claims, boolean waystones) {
    static final SiteCapabilities ALL = new SiteCapabilities(true,true);
    static SiteCapabilities installed() {
        var mods=ModList.get();
        return new SiteCapabilities(mods.isLoaded("ftbchunks"),mods.isLoaded("waystones"));
    }
    boolean supports(SiteMode.Flag flag) {
        return switch(flag) { case CLAIMS -> claims; case WAYSTONES -> waystones; default -> true; };
    }
    List<SiteMode.Flag> flags() {
        return Arrays.stream(SiteMode.Flag.values()).filter(this::supports).toList();
    }
    boolean canAdd(SiteMode current,SiteMode.Flag flag) {
        return supports(flag) && !current.overlaps(adds(flag));
    }
    private SiteMode adds(SiteMode.Flag flag) { return flag==SiteMode.Flag.ALL ? new SiteMode(claims,true,waystones) : flag.adds; }
    SiteMode add(SiteMode current,SiteMode.Flag flag) {
        if (!supports(flag)) throw new IllegalArgumentException("Option " + flag.token + " requires " + (flag==SiteMode.Flag.CLAIMS?"FTB Chunks":"Waystones"));
        return current.with(flag,adds(flag));
    }
    String describe(SiteMode sites,boolean force) {
        var fields=new StringJoiner(" ").add("forceExisting="+force);
        if (claims) fields.add("ignoreClaims="+sites.ignoreClaims());
        fields.add("ignoreStructures="+sites.ignoreStructures());
        if (waystones) fields.add("ignoreWaystones="+sites.ignoreWaystones());
        return fields+warnings(sites);
    }
    String warnings(SiteMode sites) {
        var warnings=new StringJoiner("; ");
        if (claims && sites.ignoreClaims()) warnings.add("FTB claims ignored (including team bindings)");
        if (sites.ignoreStructures()) warnings.add("structure references and valid starts ignored");
        if (waystones && sites.ignoreWaystones()) warnings.add("Waystones guard ignored");
        return warnings.length()==0?"":"; WARNING: "+warnings;
    }
}
