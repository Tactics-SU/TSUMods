package dk.trains;

import com.mojang.serialization.Codec;
import java.util.function.Supplier;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/** Row meshes for straight ends. Keep the original invisible cells and all existing IDs. */
final class CargoEngine extends Engine {
    static final IntegerProperty ROW=IntegerProperty.create("row",0,Layout.LENGTH-1);
    static final IntegerProperty COLOR=IntegerProperty.create("color",0,Layout.SPEC.paintOrder().size()-1);
    static boolean straight(BlockState state){return state.getBlock() instanceof CargoEngine;}
    private static final Supplier<DataComponentType<Boolean>> TYPE=Livery.TYPES.register("straight",()->
        DataComponentType.<Boolean>builder().persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL).build());

    static void init(){}
    CargoEngine(Properties properties,Stock stock){
        super(properties,stock);
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){
        builder.add(BACK,ROW,COLOR);
    }
    static boolean straight(ItemStack stack){
        var stock=Works.stock(stack);
        return stock!=null && stock.cargo() && stack.getOrDefault(TYPE.get(),false);
    }
    static ItemStack shape(ItemStack stack,boolean straight){
        if(straight)stack.set(TYPE.get(),true);else stack.remove(TYPE.get());
        return stack;
    }
}
