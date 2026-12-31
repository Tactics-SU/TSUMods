package dk.trains.wagon.infrastructure.client;

import dk.trains.readout.presentation.internal.client.BinScreen;
import dk.trains.readout.presentation.internal.client.GoodsScreen;
import dk.trains.readout.presentation.internal.client.TankScreen;
import dk.trains.readout.presentation.internal.client.WorksScreen;
import dk.trains.wagon.infrastructure.BinMenu;
import dk.trains.wagon.infrastructure.GoodsMenu;
import dk.trains.wagon.infrastructure.TankMenu;
import dk.trains.wagon.infrastructure.Works;

import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

public final class CargoScreens {
    private CargoScreens() {}

    public static void register(RegisterMenuScreensEvent event) {
        event.register(Works.TYPE.get(), WorksScreen<Works.Menu>::new);
        event.register(BinMenu.TYPE.get(), BinScreen<BinMenu>::new);
        event.register(TankMenu.TYPE.get(), TankScreen<TankMenu>::new);
        event.register(GoodsMenu.TYPE.get(), GoodsScreen<GoodsMenu>::new);
    }
}
