package su.tactics.multiblocks.api;

import java.util.*;
import java.util.function.*;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public final class Multiblocks {
    private Multiblocks() {}
    public record Entry(Blueprint plan, Block anchor, Function<BlockState,Direction> front,
                        Block icon, Predicate<ItemStack> tool, Predicate<Level> visible) {}
    private static final Map<ResourceLocation,Entry> registry=new LinkedHashMap<>();
    public static void register(Entry entry) {
        if(entry.plan().cells().stream().anyMatch(c->c.airOption()!=null))
            throw new IllegalArgumentException("Optional slots require Features.register and a count rule");
        put(entry);
    }
    static void put(Entry entry) {
        if(registry.putIfAbsent(entry.plan.id(),entry)!=null)
            throw new IllegalArgumentException("Duplicate "+entry.plan.id());
    }
    public static Collection<Entry> entries() { return Collections.unmodifiableCollection(registry.values()); }
}
