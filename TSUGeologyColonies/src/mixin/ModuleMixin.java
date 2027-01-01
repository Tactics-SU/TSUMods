package su.tactics.geocolonies.mixin;

import com.minecolonies.core.colony.buildings.modules.MinerLevelManagementModule;
import com.minecolonies.core.entity.ai.workers.util.MineNode;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.tactics.geocolonies.*;
import java.util.List;

@Mixin(value=MinerLevelManagementModule.class,remap=false)
public abstract class ModuleMixin implements Desk {
    @Shadow private int currentLevel;
    @Shadow private MineNode activeNode;
    @Shadow private MineNode oldNode;
    @Unique private Project geoDocument;
    @Unique private Tag geoUnreadable;
    @Unique private String geoMessage;

    public Project geoProject() { return geoDocument; }
    public void geoSet(Project project) {
        geoDocument=project;
        geoUnreadable=null;
        geoMessage=null;
    }
    public String geoStatus() {
        return geoDocument==null?"Без проекта":geoUnreadable!=null?"Ошибка документа; проходка остановлена":
            geoMessage==null?"Зон: "+geoDocument.targets().size()+". Ожидание шахтёра":geoMessage;
    }
    public void geoStatus(String value) { geoMessage=value; }
    public void geoSelect(int level) {
        if (currentLevel!=level) {
            currentLevel=level;
            activeNode=oldNode=null;
        }
    }

    @Inject(method="serializeNBT",at=@At("TAIL"))
    private void geoSave(HolderLookup.Provider provider, CompoundTag tag, CallbackInfo ci) {
        if (geoDocument!=null) tag.put("tsugeologycolonies",geoUnreadable!=null?geoUnreadable.copy():geoDocument.save());
    }

    @Inject(method="deserializeNBT",at=@At("TAIL"))
    private void geoRead(HolderLookup.Provider provider, CompoundTag tag, CallbackInfo ci) {
        geoSet(null);
        if (!tag.contains("tsugeologycolonies")) return;
        try {
            geoSet(Project.load(tag.getCompound("tsugeologycolonies")));
        } catch (IllegalArgumentException ex) {
            geoUnreadable=tag.get("tsugeologycolonies").copy();
            geoDocument=new Project(List.of());
        }
    }

    // Ignore UI level changes while the document owns the route.
    @Inject(method="setCurrentLevel",at=@At("HEAD"),cancellable=true)
    private void geoLock(int level,CallbackInfo ci) {
        if (geoDocument!=null) ci.cancel();
    }
}
