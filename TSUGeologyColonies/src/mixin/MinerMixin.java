package su.tactics.geocolonies.mixin;

import com.minecolonies.api.compatibility.ICompatibilityManager;
import com.minecolonies.api.entity.ai.statemachine.states.*;
import com.minecolonies.core.colony.buildings.modules.MinerLevelManagementModule;
import com.minecolonies.core.entity.ai.workers.production.EntityAIStructureMiner;
import com.minecolonies.core.entity.ai.workers.util.MineNode;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import su.tactics.geocolonies.*;

@Mixin(value=EntityAIStructureMiner.class,remap=false)
public abstract class MinerMixin {
    @Shadow private MineNode workingNode;

    @Redirect(method="triggerMinedBlock",at=@At(value="INVOKE",
        target="Lcom/minecolonies/api/compatibility/ICompatibilityManager;isLuckyBlock(Lnet/minecraft/world/level/block/Block;)Z"),allow=1)
    private boolean geoLuckyOre(ICompatibilityManager manager,Block block) {
        return !LuckyOre.disabled() && manager.isLuckyBlock(block);
    }

    @Inject(method="checkMineShaft",at=@At("RETURN"),cancellable=true)
    private void geoCheck(CallbackInfoReturnable<IAIState> result) {
        var state=result.getReturnValue();
        if (state==AIWorkerState.MINER_MINING_NODE || state==AIWorkerState.MINER_MINING_SHAFT)
            geoRoute(result,state==AIWorkerState.MINER_MINING_SHAFT,false);
    }

    @Inject(method="executeNodeMining",at=@At("HEAD"),cancellable=true)
    private void geoBeforeNode(CallbackInfoReturnable<IAIState> result) {
        geoRoute(result,false,true);
    }

    @Unique private void geoRoute(CallbackInfoReturnable<IAIState> result,boolean shaftAllowed,boolean executing) {
        var hut=((EntityAIStructureMiner)(Object)this).building;
        if (hut==null || hut.hasWorkOrder()) return;
        var module=hut.getFirstModuleOccurance(MinerLevelManagementModule.class);
        var desk=(Desk)module;
        if (desk.geoProject()==null) return;
        var step=Route.plan(module,hut.getDepthLimit(hut.getColony().getWorld()),shaftAllowed);
        // Do not generate a package-private javac switch table in the mixin package.
        var action=step.action();
        if (action==Planner.Action.NODE) {
            if (executing) workingNode=Route.select(module,step);
            else result.setReturnValue(AIWorkerState.MINER_MINING_NODE);
        } else if (action==Planner.Action.SHAFT) {
            desk.geoStatus(shaftAllowed?"Углубление ствола":"Нужен более глубокий горизонт");
            if (!shaftAllowed) result.setReturnValue(executing?AIWorkerState.MINER_CHECK_MINESHAFT:AIWorkerState.IDLE);
        } else {
            desk.geoStatus(action==Planner.Action.FINISHED?"Проект выполнен":
                action==Planner.Action.NEED_DEPTH?"Ограничение глубины хижины":"Нет прохода к цели");
            result.setReturnValue(AIWorkerState.IDLE);
        }
    }
}
