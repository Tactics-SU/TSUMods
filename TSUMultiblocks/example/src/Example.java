package org.example.multiblock;

import java.util.List;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import su.tactics.multiblocks.api.Features.*;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import su.tactics.multiblocks.api.*;
import su.tactics.multiblocks.api.Blueprint.*;

@Mod("mbexample")
public final class Example {
    public Example(IEventBus bus) {
        Chamber.BLOCKS.register(bus);
        Chamber.ITEMS.register(bus);
        bus.addListener((FMLCommonSetupEvent event)->event.enqueueWork(Example::install));
    }
    public static void install() {
        Chamber.install();
        var base=BlockPos.ZERO;
        var plan=new Blueprint(ResourceLocation.fromNamespaceAndPath("mbexample","lantern"),base,List.of(
            Cell.part("base",base,Option.block("base",Blocks.LODESTONE)),
            Cell.support("floor",base.below()),
            Cell.part("post",base.above(),Option.block("oak",Blocks.OAK_FENCE),Option.block("birch",Blocks.BIRCH_FENCE)),
            Cell.part("lamp",base.above(2),Option.block("lamp",Blocks.LANTERN))
        ),List.of());
        register(plan,"short");
        var tall=new Blueprint(ResourceLocation.fromNamespaceAndPath("mbexample","tower"),base,List.of(
            Cell.part("base",base,Option.block("base",Blocks.LODESTONE)),
            Cell.support("floor",base.below()),
            Cell.part("lower",base.above(),Option.block("oak",Blocks.OAK_FENCE),Option.block("birch",Blocks.BIRCH_FENCE)),
            Cell.part("upper",base.above(2),Option.block("oak",Blocks.OAK_FENCE),Option.block("birch",Blocks.BIRCH_FENCE)),
            Cell.part("lamp",base.above(3),Option.block("lamp",Blocks.LANTERN))
        ),List.of());
        register(tall,"tall");
    }
    private static void register(Blueprint plan,String name){
        var rules=name.equals("tall")?List.of(Rule.same("mbexample.same",Set.of("lower","upper"))):List.<Rule>of();
        Features.register(new Multiblocks.Entry(plan,Blocks.LODESTONE,s->Direction.SOUTH,
            Blocks.LODESTONE,s->false,l->true),new Profile("mbexample."+name,rules,
            List.of(new Port("base","mbexample.signal",()->new ItemStack(net.minecraft.world.item.Items.REDSTONE),
                Flow.IN,f->f)),null,(level,pos,result)->List.of(Component.translatable(
                    level.hasNeighborSignal(pos)?"mbexample.powered":"mbexample.idle"))));
    }
}
