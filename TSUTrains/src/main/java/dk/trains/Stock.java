package dk.trains;

import java.util.function.Supplier;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockBehaviour;

enum Stock {
    DIESEL("locomotive", 4), FRONT_DIESEL("diesel_front", 4), ELECTRIC("electric", 4), STEAM("steam", 4),
    BOXCAR("boxcar", 4), TANKER("tanker", 4), HOPPER("hopper", 4),
    FLATBED("flatbed", 0), LUMBER("lumber", 3), MAIL("mail", 4),
    COACH("coach", 4), COMMUTER("commuter", 5), TRAM("tram", 4);

    final String id;
    final int top;
    final Layout.Profile profile;
    final Supplier<Engine> block;
    final Supplier<Item> item;
    final java.util.List<Supplier<Item>> paints;

    Stock(String id, int top) {
        this.id = id;
        this.top = top;
        profile = Layout.SPEC.profiles().get(Layout.SPEC.vehicles().get(id).profile());
        block = Trains.BLOCKS.registerBlock(id.equals("locomotive") ? "engine" : id,
                properties -> new Engine(properties, this),
                BlockBehaviour.Properties.of().strength(2, 1200).noLootTable().noOcclusion());
        var variants = new java.util.ArrayList<Supplier<Item>>();
        for (int i = 0; i < (lowRoofSeries()
                ? Layout.SPEC.paintOrder().size() : 1); i++) {
            int paint = i;
            String name = i == 0 ? id : id + "_" + Layout.SPEC.paintOrder().get(i);
            variants.add(Trains.ITEMS.register(name, () -> new Trains.Body(this, paint)));
        }
        paints = java.util.List.copyOf(variants);
        item = paints.getFirst();
    }

    boolean lowRoofSeries() { return id.equals("tram") || id.equals("coach") || id.equals("locomotive") || id.equals("diesel_front"); }
    boolean powered() { return profile.controls() != null; }
    boolean passenger() { return profile.seatRows() != null; }
    boolean door(int row, int col) {
        return profile.doors().contains(row) && Layout.allowsDoor(row, col, Layout.SPEC.doorZone().platformHeight());
    }
    boolean seat(int row, int col) {
        return passenger() && profile.seatColumns().contains(col)
                && row >= profile.seatRows().getFirst() && row <= profile.seatRows().getLast();
    }
    boolean partition(int row) { return profile.partition() != null && profile.partition() == row; }
    boolean cabMount(int row, int col) {
        return powered() && col == Layout.CENTER && (row == profile.controls() || row == profile.driver());
    }
}
