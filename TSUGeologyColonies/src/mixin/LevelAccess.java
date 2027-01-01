package su.tactics.geocolonies.mixin;

import java.util.Queue;
import com.minecolonies.core.entity.ai.workers.util.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value=MinerLevel.class,remap=false)
public interface LevelAccess {
    @Accessor("openNodes") Queue<MineNode> geoOpen();
}
