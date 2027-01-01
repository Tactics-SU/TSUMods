package lab.craftoria.roxycompat.mixin;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import me.cortex.nvidium.managers.SectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = SectionManager.class, remap = false)
public interface ResidentSectionsAccess {
    @Accessor(value = "section2id", remap = false)
    Long2IntOpenHashMap tsu$resident();

    @Accessor(value = "hiddenSectionKeys", remap = false)
    LongSet tsu$hidden();
}
