package su.tactics.engineering.api;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import java.util.Objects;

/** Horizontal outward front; local terminal (origin.x()+1, origin.y(), 0). */
public record CenterLayout(Direction front, Block sectionBlock, FixedLayout.Origin origin) {
    public CenterLayout {
        Objects.requireNonNull(sectionBlock);
        if (!front.getAxis().isHorizontal() || origin==null || origin==FixedLayout.Origin.LEGACY)
            throw new IllegalArgumentException("Invalid center orientation");
    }
}
