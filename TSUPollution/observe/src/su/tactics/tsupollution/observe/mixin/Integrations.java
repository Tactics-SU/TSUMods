package su.tactics.tsupollution.observe.mixin;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Select before Mixin reads any optional target. Selected injections remain mandatory. */
public final class Integrations implements IMixinConfigPlugin {
    @Override public List<String> getMixins() {
        var mods=LoadingModList.get();
        return select(id -> mods.getModFileById(id)!=null);
    }
    static List<String> select(Predicate<String> installed) {
        var names=new ArrayList<String>();
        if(installed.test("mekanism")) {
            names.add("MekOwner");
            names.add("MekRecipe");
            if(installed.test("mekanismgenerators"))names.add("GasBurner");
        }
        if(installed.test("modern_industrialization")) {
            names.add("MiRecipe");
            names.add("BoilerOwner");
            names.add("BoilerFuel");
            if(installed.test("extended_industrialization") && installed.test("tesseract_api"))
                names.add("EiRecipe");
        }
        if(installed.test("create")) {
            names.add("BlazeFuel");
            if(installed.test("createaddition")) {
                names.add("LiquidItem");
                names.add("LiquidFuel");
            }
            if(installed.test("simulated") && installed.test("sable"))names.add("PortableFuel");
        }
        return names;
    }
    @Override public void onLoad(String pkg) {}
    @Override public String getRefMapperConfig() {return null;}
    @Override public boolean shouldApplyMixin(String target,String mixin) {return true;}
    @Override public void acceptTargets(Set<String> own,Set<String> other) {}
    @Override public void preApply(String target,ClassNode node,String mixin,IMixinInfo info) {}
    @Override public void postApply(String target,ClassNode node,String mixin,IMixinInfo info) {}
}
