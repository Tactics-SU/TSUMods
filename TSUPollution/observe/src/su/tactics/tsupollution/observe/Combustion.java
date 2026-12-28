package su.tactics.tsupollution.observe;

import com.mojang.logging.LogUtils;
import java.util.HashSet;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.entity.BlockEntity;
import su.tactics.tsupollution.api.PollutionAPI.Kind;

public final class Combustion {
    private Combustion() {}
    public static final ScopedValue<BlockEntity> OWNER=ScopedValue.newInstance();
    private static final HashSet<String> warned=new HashSet<>();
    static void clearWarnings(){warned.clear();}
    private static <T> boolean tag(Registry<T> registry,ResourceLocation id,ResourceLocation tag) {
        return registry.getHolder(id).map(h->h.is(TagKey.create(registry.key(),tag))).orElse(false);
    }
    static boolean enabled(String adapter,ResourceLocation machine) {
        return FuelRules.current.enabled(adapter,machine,t->tag(BuiltInRegistries.BLOCK,machine,t),!adapter.equals("furnace")||machine.toString().equals("minecraft:furnace"));
    }
    public static double dose(double amount,double heat,double factor) {
        if(!Double.isFinite(amount)||amount<=0||!Double.isFinite(heat)||heat<0)throw new IllegalArgumentException("amount/heat");
        double result=amount*heat*2/1200*factor;
        if(!Double.isFinite(result))throw new IllegalArgumentException("dose overflow");
        return result;
    }
    public static boolean report(ServerLevel level,BlockPos pos,ResourceLocation machine,String adapter,Kind kind,
                                 ResourceLocation fuel,double amount,double heat,Predicate<ResourceLocation> gasTags) {
        if(!enabled(adapter,machine))return false;
        var rule=FuelRules.current.lookup(kind,fuel,switch(kind) {
            case ITEM -> t->tag(BuiltInRegistries.ITEM,fuel,t);
            case FLUID -> t->tag(BuiltInRegistries.FLUID,fuel,t);
            case GAS -> gasTags;
        });
        // A pre-05 save knows the fuel ID, but not how many ticks made up a whole item.
        boolean legacy=adapter.equals("furnace") && heat==0;
        double ticks=legacy?1:rule!=null&&rule.ticks()>0?rule.ticks():heat;
        double factor=rule==null?1:rule.factor();
        double raw=dose(amount,ticks,factor);
        if(factor==0)return true;
        if(ticks==0) {
            if(warned.size()<128&&warned.add(kind+":"+fuel))LogUtils.getLogger().warn("TSUP missing heat for {} {}; set ticks in combustion datapack",kind,fuel);
            return false;
        }
        Observe.emit(level,pos,Meter.Source.BURN,raw,Math.round(amount*ticks),machine,fuel);
        return true;
    }
    public static void boiler(BlockEntity owner,Kind kind,ResourceLocation fuel,long amount,double heat) {
        if(owner!=null && owner.getLevel() instanceof ServerLevel level)
            report(level,owner.getBlockPos(),BuiltInRegistries.BLOCK.getKey(owner.getBlockState().getBlock()),"mi_boiler",kind,fuel,amount,heat,t->false);
    }
}
