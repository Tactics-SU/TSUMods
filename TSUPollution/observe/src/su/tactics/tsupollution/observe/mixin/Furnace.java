package su.tactics.tsupollution.observe.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.tactics.tsupollution.observe.Sources;
import su.tactics.tsupollution.observe.Combustion;
import su.tactics.tsupollution.api.PollutionAPI.Kind;
import net.minecraft.resources.ResourceLocation;

@Mixin(value=AbstractFurnaceBlockEntity.class,remap=false)
abstract class Furnace {
    @Shadow int litTime;
    @Unique private static final String TSUP_FUEL="tsupollution:burning_fuel";
    @Inject(method="serverTick",at=@At(value="INVOKE",target="Lnet/minecraft/world/item/ItemStack;hasCraftingRemainingItem()Z"),require=1,allow=1)
    private static void tsup$ignite(Level world,BlockPos pos,BlockState state,AbstractFurnaceBlockEntity be,CallbackInfo ci) {
        if(world instanceof ServerLevel && ((Furnace)(Object)be).litTime>0) {
            var stack=be.getItem(1);
            var data=be.getPersistentData();
            data.putString(TSUP_FUEL,BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
            data.putInt("tsupollution:duration",((Furnace)(Object)be).litTime);
            data.putInt("tsupollution:heat",stack.getBurnTime(null));
        }
    }
    @Inject(method="serverTick",at=@At(value="FIELD",opcode=Opcodes.PUTFIELD,ordinal=0,
            target="Lnet/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity;cookingProgress:I",shift=At.Shift.AFTER),require=1,allow=1)
    private static void tsup$work(Level world,BlockPos pos,BlockState state,AbstractFurnaceBlockEntity be,CallbackInfo ci,
                                  @Local RecipeHolder<?> recipe) {
        if(state.is(Blocks.FURNACE) && world instanceof ServerLevel level)Sources.smelt(level,pos,recipe.id().toString());
    }
    @Inject(method="serverTick",at=@At("RETURN"),require=1,allow=1)
    private static void tsup$burn(Level world,BlockPos pos,BlockState state,AbstractFurnaceBlockEntity be,CallbackInfo ci) {
        if(!(world instanceof ServerLevel level) || ((Furnace)(Object)be).litTime<=0)return;
        var data=be.getPersistentData();
        int duration=data.getInt("tsupollution:duration");
        int heat=data.getInt("tsupollution:heat");
        var fuel=ResourceLocation.tryParse(data.getString(TSUP_FUEL));
        if(fuel==null)fuel=ResourceLocation.fromNamespaceAndPath("tsupollution","unknown");
        if(!Combustion.report(level,pos,BuiltInRegistries.BLOCK.getKey(state.getBlock()),"furnace",Kind.ITEM,
                fuel,1.0/Math.max(1,duration),heat>0?heat:duration,t->false))return;
        // Vanilla only dirties on transitions/outputs. Preserve progress after an intermediate save,
        // without comparator updates, getChunk(), or another reference to the block entity.
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if(chunk!=null && !chunk.isUnsaved())chunk.setUnsaved(true);
    }
}
