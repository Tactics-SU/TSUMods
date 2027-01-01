package su.tactics.multiblocks.client;

import java.util.*;
import java.util.function.*;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import su.tactics.multiblocks.api.*;
import su.tactics.multiblocks.api.Blueprint.*;
import su.tactics.multiblocks.api.Inspection.*;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.*;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.*;

import snownee.jade.api.*;
import net.minecraft.nbt.CompoundTag;

@WailaPlugin
public final class JadePlugin implements IWailaPlugin {
    @Override public void registerClient(IWailaClientRegistration r){
        JadeClient.register(r);
    }
}

// Jade instantiates the plugin on dedicated servers. Keep client lambdas out of its bytecode.
final class JadeClient {
    static void register(IWailaClientRegistration r){
        Projection.jade=true;
        r.addRayTraceCallback((hit,current,original)->{
            var g=Projection.focus();
            if(g==null) return current;
            var mc=Minecraft.getInstance();
            return r.blockAccessor().level(mc.level).player(mc.player).serverConnected(false)
                .hit(new BlockHitResult(g.pos().getCenter(),Direction.UP,g.pos(),false))
                .serverData(new CompoundTag()).blockState(g.state()).fakeBlock(g.stack())
                .blockEntity(()->null).build();
        });
        r.addTooltipCollectedCallback((box,accessor)->{
            var g=Projection.focus();
            if(g==null && accessor instanceof BlockAccessor real){
                if(Projection.isAnchor(real.getPosition())) for(var note:Projection.notes) box.getTooltip().add(note);
                var tip=Projection.problem(real.getPosition());
                if(tip!=null) box.getTooltip().add(tip);
            }
            if(g!=null && accessor instanceof BlockAccessor b && b.getPosition().equals(g.pos()))
                {
                    box.getTooltip().add(g.candidate()?g.tip():Component.translatable("tsumultiblocks.count",g.left()));
                    var port=Projection.portTips.get(g.pos());
                    if(port!=null) box.getTooltip().add(port);
                }
        });
    }
}
