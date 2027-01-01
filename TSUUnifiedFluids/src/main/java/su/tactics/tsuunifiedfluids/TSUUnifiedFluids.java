package su.tactics.tsuunifiedfluids;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import su.tactics.tsuunifiedfluids.config.RuleSet;
import su.tactics.tsuunifiedfluids.core.Unifier;
import su.tactics.tsuunifiedfluids.network.AliasCheck;

@Mod(TSUUnifiedFluids.MOD_ID)
public final class TSUUnifiedFluids {
    public static final String MOD_ID = "tsuunifiedfluids";

    public TSUUnifiedFluids(IEventBus modBus) {
        Unifier.get(); // includes private config import before the first rule snapshot
        RuleSet.writeDefaultIfMissing(FMLPaths.CONFIGDIR.get());
        modBus.addListener(AliasCheck::registerPayloads);
        modBus.addListener(AliasCheck::registerTask);
    }
}
