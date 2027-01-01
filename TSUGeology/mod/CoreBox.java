package tsu.geology.mod;

import java.util.*;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import tsu.geology.mod.api.CoreSample;

public final class CoreBox extends Item {
    static volatile BiConsumer<Player,CoreSample> display=(p,c)->{};
    CoreBox(){super(new Properties().stacksTo(1));}
    static ItemStack make(Bore b,BlockPos collar,long tick){
        var stack=new ItemStack(Rig.box.get());
        stack.set(DataComponents.CUSTOM_DATA,CustomData.of(CoreCodec.encode(b,collar,tick)));return stack;
    }
    public Optional<CoreSample> observation(ItemStack stack){
        if(!stack.is(this))return Optional.empty();
        return CoreCodec.decode(stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag());
    }
    public void appendHoverText(ItemStack s,TooltipContext context,List<Component> lines,TooltipFlag flag){
        observation(s).ifPresentOrElse(c->{
            lines.add(Component.literal(c.collar().toShortString()+" · 0…"+c.lastDepth()+" m"));
            lines.add(Component.translatable("geo.rb.open"));
        },()->lines.add(Component.translatable("geo.rb.invalid")));
    }
    public InteractionResultHolder<ItemStack> use(Level l,Player p,InteractionHand hand){
        var stack=p.getItemInHand(hand);if(l.isClientSide)observation(stack).ifPresent(c->display.accept(p,c));
        return InteractionResultHolder.sidedSuccess(stack,l.isClientSide);
    }
}
