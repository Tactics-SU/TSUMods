package su.tactics.tsupollution.observe;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.fluids.FluidStack;
import su.tactics.tsupollution.api.PollutionAPI.Kind;

public final class CreateBurn {
    private CreateBurn() {}
    private static BlockPos position(ServerLevel level,BlockPos local) {
        return net.neoforged.fml.ModList.get().isLoaded("sable") ? Projection.world(level,local) : local;
    }
    private static final class Projection {
        static BlockPos world(ServerLevel level,BlockPos local) {
            var center=local.getCenter();
            var projected=dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.projectOutOfSubLevel(level,center);
            return projected==center ? local : BlockPos.containing(projected);
        }
    }
    public static boolean finiteFuel(int ticks,boolean infinite) {return ticks>0 && !infinite;}
    public static void portable(BlockEntity owner,ItemStack fuel,int ticks,boolean infinite) {
        if(owner.getLevel() instanceof ServerLevel level && finiteFuel(ticks,infinite) && !fuel.isEmpty())
            Combustion.report(level,position(level,owner.getBlockPos()),BuiltInRegistries.BLOCK.getKey(owner.getBlockState().getBlock()),
                    "create_burner",Kind.ITEM,BuiltInRegistries.ITEM.getKey(fuel.getItem()),1,ticks,t->false);
    }
    public static boolean consumed(boolean simulate,int before,int after) {
        return !simulate && before>0 && after==before-1;
    }
    public static void debit(ItemStack stack,int count,Operation<Void> original,Level world,BlockPos pos,boolean simulate) {
        if(simulate || !(world instanceof ServerLevel level)) { original.call(stack,count); return; }
        int before=stack.getCount();
        var fuel=BuiltInRegistries.ITEM.getKey(stack.getItem());
        int heat=Math.max(0,stack.getBurnTime(null));
        original.call(stack,count);
        if(consumed(false,before,stack.getCount()))
            Combustion.report(level,position(level,pos),BuiltInRegistries.BLOCK.getKey(world.getBlockState(pos).getBlock()),
                    "create_burner",Kind.ITEM,fuel,1,heat,t->false);
    }
    public static void drain(BlockEntity owner,FluidStack spent,int ticksPerBucket) {
        if(!spent.isEmpty() && owner.getLevel() instanceof ServerLevel level)
            Combustion.report(level,position(level,owner.getBlockPos()),BuiltInRegistries.BLOCK.getKey(owner.getBlockState().getBlock()),
                    "create_burner",Kind.FLUID,BuiltInRegistries.FLUID.getKey(spent.getFluid()),spent.getAmount(),
                    Math.max(0,ticksPerBucket)/1000.,t->false);
    }
}
