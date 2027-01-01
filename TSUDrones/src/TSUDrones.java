package su.tactics.drones;

import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.capabilities.*;
import net.neoforged.neoforge.common.*;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.*;

@Mod(TSUDrones.ID)
public final class TSUDrones {
    public static final String ID="tsudrones";
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(ID);
    public static final DeferredItem<Item> STATION=ITEMS.registerSimpleItem("station",new Item.Properties().stacksTo(1));
    public static final DeferredItem<Item> DRONE=ITEMS.registerSimpleItem("drone",new Item.Properties().stacksTo(16));
    private static final ModConfigSpec.Builder CONFIG=new ModConfigSpec.Builder();
    static final ModConfigSpec.IntValue LIMIT=CONFIG.defineInRange("dronesPerStation",4,1,16);
    static final ModConfigSpec.IntValue RANGE=CONFIG.defineInRange("range",32,1,96);
    static final ModConfigSpec.IntValue CAPACITY=CONFIG.defineInRange("stationFE",100000,1000,100000000);
    static final ModConfigSpec.IntValue COST=CONFIG.defineInRange("flightFE",100,1,1000);
    static final ModConfigSpec.IntValue RATE=CONFIG.defineInRange("chargeFEPerTick",5,1,1000);
    static final ModConfigSpec.IntValue SPEED=CONFIG.defineInRange("blocksPerSecond",10,1,40);

    public TSUDrones(IEventBus bus, ModContainer container) {
        ITEMS.register(bus);
        container.registerConfig(ModConfig.Type.SERVER,CONFIG.build());
        bus.addListener((RegisterCapabilitiesEvent e)->e.registerItem(Capabilities.EnergyStorage.ITEM,
            (stack,ctx)->new Station(stack),STATION.get()));
        bus.addListener((RegisterPayloadHandlersEvent e)->e.registrar("1")
            .playToClient(Scene.TYPE,Scene.CODEC,(scene,ctx)->Scene.receive(scene)));
        var game=NeoForge.EVENT_BUS;
        game.addListener((RegisterCommandsEvent e)->Controls.register(e.getDispatcher()));
        game.addListener((ServerTickEvent.Post e)->Dispatch.tick(e.getServer()));
        game.addListener((PlayerEvent.PlayerLoggedOutEvent e)->Controls.forget(e.getEntity().getUUID()));
        game.addListener((ServerStoppedEvent e)->Controls.clear());
    }
}
