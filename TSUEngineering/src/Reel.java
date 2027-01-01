package su.tactics.engineering;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.*;

import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.network.chat.Component;

final class Reel extends Item {
    Reel(){super(new Properties());}
    static Component message(String key,Object... args){
        return Component.translatable("wire.tsuengineering."+key,args);
    }
    static BlockPos start(Level l,ItemStack stack){
        var tag=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        return tag.contains("from") && tag.getString("dimension").equals(l.dimension().location().toString())
            ? BlockPos.of(tag.getLong("from")) : null;
    }
    static boolean allowed(ServerLevel l,BlockPos p,ServerPlayer user,InteractionHand hand){
        return user.mayBuild() && l.mayInteract(user,p) && l.getWorldBorder().isWithinBounds(p)
            && (!net.neoforged.fml.ModList.get().isLoaded("ftbchunks")||Claims.edit(user,p,hand));
    }
    private static class Claims {
        static boolean edit(ServerPlayer player,BlockPos p,InteractionHand hand){
            var api=dev.ftb.mods.ftbchunks.api.FTBChunksAPI.api();
            return api.isManagerLoaded() && !api.getManager().shouldPreventInteraction(player,hand,p,
                dev.ftb.mods.ftbchunks.api.Protection.EDIT_BLOCK,null);
        }
    }
    private static void cancel(ItemStack stack){
        CustomData.update(DataComponents.CUSTOM_DATA,stack,t->{t.remove("from");t.remove("dimension");});
    }
    public InteractionResultHolder<ItemStack> use(Level level,net.minecraft.world.entity.player.Player player,InteractionHand hand){
        var stack=player.getItemInHand(hand);
        // A non-interactive block can fall through to Item.use too.
        if(!player.isShiftKeyDown() || start(level,stack)==null ||
                player.pick(player.blockInteractionRange(),1,false).getType()!=HitResult.Type.MISS)
            return InteractionResultHolder.pass(stack);
        if(!level.isClientSide){
            cancel(stack);
            player.displayClientMessage(message("cancel"),true);
        }
        return InteractionResultHolder.sidedSuccess(stack,level.isClientSide);
    }
    public InteractionResult useOn(UseOnContext c){
        var p=c.getClickedPos().immutable();
        if(!(c.getLevel().getBlockState(p).getBlock() instanceof Socket.Face))return InteractionResult.PASS;
        if(!(c.getLevel() instanceof ServerLevel l))return InteractionResult.SUCCESS;
        if(!(c.getPlayer() instanceof ServerPlayer player)||!allowed(l,p,player,c.getHand()))return InteractionResult.FAIL;
        var stack=c.getItemInHand();
        var from=start(l,stack);
        Component msg;
        if(from==null){
            CustomData.update(DataComponents.CUSTOM_DATA,stack,t->{
                t.putLong("from",p.asLong());t.putString("dimension",l.dimension().location().toString());
            });
            msg=message("start");
        }else if(from.equals(p)){
            cancel(stack);
            msg=message("cancel");
        }else{
            var result=Wires.of(l).use(l,player,c.getHand(),stack,Span.socket(l,from),Span.socket(l,p),player.isShiftKeyDown());
            if(result.success())cancel(stack);
            msg=result.message();
        }
        player.displayClientMessage(msg,true);
        return InteractionResult.CONSUME;
    }
}
