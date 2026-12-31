package dk.trains.wagon.infrastructure;

import dk.trains.readout.presentation.internal.WorkbenchView;

import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.fml.ModList;

import java.util.function.Supplier;

public enum Stock implements WorkbenchView.Vehicle {
    DIESEL("locomotive", 4),
    FRONT_DIESEL("diesel_front", 4),
    BOXCAR("boxcar", 4),
    BOX_TWIN("boxcar_twin", 4),
    BOX_QUAD("boxcar_quad", 4),
    TANKER("tanker", 4),
    TWIN("tanker_twin", 4),
    QUAD("tanker_quad", 4),
    COACH("coach", 4),
    TRAM("tram", 4),
    BATTERY("battery", 4),
    BATTERY_TWIN("battery_twin", 4),
    BATTERY_QUAD("battery_quad", 4),
    GOODS("goods", 4),
    GOODS_TWIN("goods_twin", 4),
    GOODS_QUAD("goods_quad", 4);

    public final String id;
    public final int top;
    public final Layout.Profile profile;
    public final Supplier<Engine> block;
    public final Supplier<CargoEngine> straight;
    public final Supplier<Item> item;

    Stock(String id, int top) {
        this.id = id;
        this.top = top;
        profile = Layout.SPEC.profiles().get(Layout.SPEC.vehicles().get(id).profile());
        block =
                Trains.BLOCKS.registerBlock(
                        id.equals("locomotive") ? "engine" : id,
                        properties ->
                                lowRoofSeries()
                                        ? new LitEngine(properties, this)
                                        : new Engine(properties, this),
                        BlockBehaviour.Properties.of()
                                .strength(2, 1200)
                                .noLootTable()
                                .noOcclusion());
        straight =
                cargo()
                        ? Trains.BLOCKS.registerBlock(
                                id + "_straight",
                                properties -> new CargoEngine(properties, this),
                                BlockBehaviour.Properties.of()
                                        .strength(2, 1200)
                                        .noLootTable()
                                        .noOcclusion())
                        : null;
        item = Trains.ITEMS.register(id, () -> new WagonItem(this));
    }

    public int cells() {
        return Layout.SPEC.vehicles().get(id).cells();
    }

    public boolean available() {
        return !battery() || ModList.get().isLoaded("createaddition");
    }

    public boolean battery() {
        return cells() > 0;
    }

    public boolean cargo() {
        return battery() || tanker() || freight();
    }

    public int bins() {
        return Layout.SPEC.vehicles().get(id).bins();
    }

    boolean goods() {
        return Layout.SPEC.vehicles().get(id).goods();
    }

    public boolean freight() {
        return bins() > 0;
    }

    public boolean tanker() {
        return Layout.SPEC.vehicles().get(id).vessels() > 0;
    }

    boolean lowRoofSeries() {
        return id.equals("tram")
                || id.equals("coach")
                || id.equals("locomotive")
                || id.equals("diesel_front");
    }

    boolean powered() {
        return profile.controls() != null;
    }

    boolean passenger() {
        return profile.seatRows() != null;
    }

    boolean door(int row, int col) {
        return profile.doors().contains(row)
                && Layout.allowsDoor(row, col, Layout.SPEC.doorZone().platformHeight());
    }

    boolean seat(int row, int col) {
        return passenger()
                && profile.seatColumns().contains(col)
                && (profile.seatPairs().contains(row) || profile.seatPairs().contains(row - 1));
    }

    boolean partition(int row) {
        return profile.partition() != null && profile.partition() == row;
    }

    boolean cabMount(int row, int col) {
        return powered()
                && col == Layout.CENTER
                && (row == profile.controls() || row == profile.driver());
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public int channels() {
        return Livery.channels(this);
    }
}
