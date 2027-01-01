package tsu.geology.mod;

import java.util.*;
import java.util.concurrent.atomic.LongAdder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

/** Published before the first spawn chunks, read from world generation workers. */
public final class FeatureGate {
    private record Scope(MinecraftServer server, DeepModel.Mask mask, LongAdder skipped) {}
    private static volatile Scope active;
    private static final Set<ResourceLocation> IDS=ids();
    private static Set<ResourceLocation> ids(){
        var set=new HashSet<ResourceLocation>();
        for(String suffix:List.of("iron_upper","iron_middle","iron_small","coal_upper","coal_lower","copper","copper_large"))
            set.add(ResourceLocation.withDefaultNamespace("ore_"+suffix));
        for(String name:List.of("antimony","bauxite","lead","lignite_coal","monazite","nickel","salt","tin","tungsten","uranium"))
            for(String prefix:List.of("ore_generator_","deepslate_ore_generator_"))set.add(ResourceLocation.fromNamespaceAndPath("modern_industrialization",prefix+name));
        for(String name:List.of("boron","lithium","cobalt","magnesium","thorium"))set.add(ResourceLocation.fromNamespaceAndPath("nuclearcraft",name+"_ore"));
        for(String name:List.of("osmium_upper","osmium_middle","osmium_small","fluorite_normal","fluorite_buried"))
            for(String suffix:List.of("","_retrogen"))set.add(ResourceLocation.fromNamespaceAndPath("mekanism","ore_"+name+suffix));
        for(String id:List.of("create:zinc_ore","occultism:ore_silver","occultism:ore_silver_deepslate"))set.add(ResourceLocation.parse(id));
        return Set.copyOf(set);
    }
    static void configure(MinecraftServer server,DeepWorld world){
        active=world==null?null:new Scope(server,world.mask,new LongAdder());
    }
    static long skipped(){var scope=active;return scope==null?0:scope.skipped.sum();}
    public static boolean skip(WorldGenLevel world,PlacedFeature feature,BlockPos pos){
        var scope=active;if(scope==null)return false;
        var l=world.getLevel();if(l.dimension()!=Level.OVERWORLD||l.getServer()!=scope.server)return false;
        var id=world.registryAccess().registryOrThrow(Registries.PLACED_FEATURE).getKey(feature);
        if(id==null||!IDS.contains(id)||!scope.mask.allows("minecraft:overworld",pos.getX()>>4,pos.getZ()>>4))return false;
        scope.skipped.increment();return true;
    }
}
