package dk.trains;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import java.util.EnumMap;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;
import java.util.function.Supplier;

/** Station-only recipes. A requirement can span several stacks of the same item or tag. */
record Assembly(List<SizedIngredient> parts,List<Integer> areas,ItemStack result) implements Recipe<RecipeInput> {
    static final DeferredRegister<RecipeType<?>> TYPES=DeferredRegister.create(Registries.RECIPE_TYPE,"tsutrains");
    static final Supplier<RecipeType<Assembly>> TYPE=TYPES.register("assembly",
            ()->RecipeType.simple(ResourceLocation.fromNamespaceAndPath("tsutrains","assembly")));
    static final Supplier<RecipeSerializer<Assembly>> SERIALIZER=Works.RECIPES.register("assembly",Serializer::new);
    static final class Serializer implements RecipeSerializer<Assembly> {
        // Leave five of the fourteen material slots free for dyes.
        static final MapCodec<Assembly> CODEC=RecordCodecBuilder.mapCodec(b->b.group(
            SizedIngredient.FLAT_CODEC.listOf(1,9).fieldOf("ingredients").forGetter(Assembly::parts),
            com.mojang.serialization.Codec.intRange(1,1_000_000_000).listOf(3,5).fieldOf("paint_micros").forGetter(Assembly::areas),
            ItemStack.STRICT_CODEC.fieldOf("result").forGetter(Assembly::result)
        ).apply(b,Assembly::new));
        static final StreamCodec<RegistryFriendlyByteBuf,Assembly> STREAM=StreamCodec.composite(
            SizedIngredient.STREAM_CODEC.apply(ByteBufCodecs.list(9)),Assembly::parts,
            ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(5)),Assembly::areas,
            ItemStack.STREAM_CODEC,Assembly::result,Assembly::new);
        public MapCodec<Assembly> codec(){return CODEC;}
        public StreamCodec<RegistryFriendlyByteBuf,Assembly> streamCodec(){return STREAM;}
    }
    @Override public RecipeType<?> getType(){return TYPE.get();}
    @Override public RecipeSerializer<?> getSerializer(){return SERIALIZER.get();}
    @Override public boolean isSpecial(){return true;}
    @Override public boolean canCraftInDimensions(int w,int h){return false;}
    @Override public ItemStack getResultItem(HolderLookup.Provider lookup){return result;}
    @Override public ItemStack assemble(RecipeInput input,HolderLookup.Provider lookup){return result.copy();}
    @Override public boolean matches(RecipeInput input,Level level){return count(parts,input).ready();}

    // A null source represents an unpainted new body. Round once per target colour.
    List<SizedIngredient> dyes(Livery source,Livery target){
        var totals=new EnumMap<DyeColor,Long>(DyeColor.class);
        for(int i=0;i<areas.size();i++)if(source==null||source.color(i)!=target.color(i))
            totals.merge(target.color(i),areas.get(i).longValue(),Long::sum);
        return totals.entrySet().stream().map(e->SizedIngredient.of(DyeItem.byColor(e.getKey()),
                Math.toIntExact(Math.ceilDiv(e.getValue(),TrainConfig.paintMicros())))).toList();
    }

    record Bill(List<SizedIngredient> parts,int[] spent,int[] have,boolean ready){}
    static Bill count(List<SizedIngredient> parts,RecipeInput inventory){
        return count(parts,inventory,new int[parts.size()]);
    }
    static Bill count(List<SizedIngredient> parts,RecipeInput inventory,int[] supplied){
        int[] used=new int[inventory.size()],have=new int[parts.size()];
        boolean ready=true;
        for(int i=0;i<parts.size();i++){
            var part=parts.get(i);
            have[i]=Math.min(part.count(),supplied[i]);
            int need=part.count()-have[i];
            for(int slot=0;slot<inventory.size();slot++){
                var stack=inventory.getItem(slot);
                if(!part.ingredient().test(stack))continue;
                int available=stack.getCount()-used[slot];
                have[i]+=available;
                int take=Math.min(available,need);
                used[slot]+=take;
                need-=take;
            }
            if(need>0)ready=false;
        }
        return new Bill(parts,used,have,ready);
    }
}
