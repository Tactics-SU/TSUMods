package test.consumer;

import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.resources.ResourceLocation;
import su.tactics.engineering.api.*;
import su.tactics.multiblocks.api.Blueprint;

/** Compile against the built JAR, no access to internal classes. */
abstract class CenterConsumer implements NetworkController {
    static Blueprint design(ResourceLocation id,net.minecraft.world.level.block.Block block,CenterLayout layout){
        return Engineering.centerBlueprint(id,block,layout);
    }
    static boolean service(BlockEntity terminal,int price){
        DataNetwork peers=Engineering.network(terminal);
        PowerSnapshot p=Engineering.power(terminal);
        return !peers.peers().isEmpty() && p.state()==PowerSnapshot.State.READY &&
            Engineering.pay(terminal,price)==PowerPayment.PAID;
    }
}
