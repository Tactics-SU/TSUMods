package su.tactics.tsuunifiedfluids.mixin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagLoader;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import su.tactics.tsuunifiedfluids.core.Unifier;

/**
 * Tag entries naming a merged id resolve to the canonical entry, which is what we want for c:steam and friends.
 * Exclusion tags are different: XyCraft hides its own steam via c:hidden_from_recipe_viewers, which must not hide
 * Mekanism steam. For the configured exclusion tags, drop plain entries that name merged ids.
 */
@Mixin(TagLoader.class)
public abstract class TagLoaderMixin {
    @Shadow
    @Final
    private String directory;

    @ModifyVariable(method = "build(Ljava/util/Map;)Ljava/util/Map;", at = @At("HEAD"), argsOnly = true)
    private Map<ResourceLocation, List<TagLoader.EntryWithSource>> tsuunifiedfluids$dropExcluded(Map<ResourceLocation, List<TagLoader.EntryWithSource>> tags) {
        Unifier unifier = Unifier.get();
        Map<ResourceLocation, List<TagLoader.EntryWithSource>> out = null;
        for (Map.Entry<ResourceLocation, List<TagLoader.EntryWithSource>> e : tags.entrySet()) {
            if (!unifier.isExcludedTag(directory, e.getKey())) {
                continue;
            }
            List<TagLoader.EntryWithSource> kept = new ArrayList<>(e.getValue().size());
            for (TagLoader.EntryWithSource entry : e.getValue()) {
                if (!entry.entry().isTag() && !entry.remove() && unifier.isMergedId(directory, entry.entry().getId())) {
                    Unifier.LOG.debug("Dropped {} from excluded tag #{} ({})", entry.entry().getId(), e.getKey(), entry.source());
                    continue;
                }
                kept.add(entry);
            }
            if (kept.size() != e.getValue().size()) {
                if (out == null) {
                    out = new HashMap<>(tags);
                }
                out.put(e.getKey(), kept);
            }
        }
        return out == null ? tags : out;
    }
}
