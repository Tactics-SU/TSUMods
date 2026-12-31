package dk.trains.wagon.infrastructure;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.google.gson.Gson;

import net.minecraft.world.item.DyeColor;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

// Coordinates are zero-based. The same file drives the offline model exporter.
public final class Layout {
    public record Profile(
            List<Integer> doors,
            Integer controls,
            Integer driver,
            List<Integer> seatRows,
            List<Integer> seatPairs,
            List<Integer> seatColumns,
            Integer partition) {
        public Profile {
            doors = List.copyOf(doors);
            seatRows = immutableOptional(seatRows);
            seatPairs = immutableOptional(seatPairs);
            seatColumns = immutableOptional(seatColumns);
        }
    }

    private static List<Integer> immutableOptional(List<Integer> values) {
        return values == null ? null : List.copyOf(values);
    }

    record Vehicle(
            String profile,
            String base,
            String zone,
            int vessels,
            int bins,
            int cells,
            boolean goods) {}

    record DoorZone(int endMargin, int platformHeight, int openingHeight) {}

    record Zone(
            int endMargin,
            List<Integer> rows,
            List<Integer> roofColumns,
            List<Integer> sideLayersFromTrackBase) {
        Zone {
            rows = immutableOptional(rows);
            roofColumns = List.copyOf(roofColumns);
            sideLayersFromTrackBase = List.copyOf(sideLayersFromTrackBase);
        }
    }

    enum Face {
        ROOF,
        SIDE_LOW_COLUMN,
        SIDE_HIGH_COLUMN,
        FRONT,
        REAR,
        BOTTOM
    }

    public record Glass(int first, int last, float halfWidth, int quarterSteps) {}

    public record Spec(
            List<List<Float>> tankProfile,
            Glass sightGlass,
            int length,
            int width,
            int layers,
            int maxHeightFromTrackBase,
            int bodyOffset,
            int renderColumn,
            List<String> paintOrder,
            DoorZone doorZone,
            Map<String, Zone> connectorZones,
            Map<String, List<Integer>> bogeys,
            Map<String, Profile> profiles,
            Map<String, Vehicle> vehicles) {
        public Spec {
            tankProfile = tankProfile.stream().map(List::copyOf).toList();
            paintOrder = List.copyOf(paintOrder);
            connectorZones = Map.copyOf(connectorZones);
            var spans = new LinkedHashMap<String, List<Integer>>();
            bogeys.forEach((key, value) -> spans.put(key, List.copyOf(value)));
            bogeys = java.util.Collections.unmodifiableMap(spans);
            profiles = Map.copyOf(profiles);
            vehicles = Map.copyOf(vehicles);
        }
    }

    public static final Spec SPEC = load();
    public static final int WIDTH = SPEC.width(), LENGTH = SPEC.length(), CENTER = WIDTH / 2;
    public static final int AREA = LENGTH * WIDTH;
    static final Map<Integer, Integer> FRONTS = new LinkedHashMap<>();
    private static final Set<Integer> PIVOTS = new HashSet<>();

    static {
        // Existing saves encode the part number as layer * 100 + row * 5 + column.
        if (LENGTH != 20 || WIDTH != 5 || SPEC.layers() != 6) {
            throw new IllegalStateException("Unexpected body grid or roof layer count");
        }
        // Straight track occupies the first cell, floor and small bogey share the second.
        if (SPEC.bodyOffset() != 1
                || SPEC.renderColumn() != CENTER - 1
                || SPEC.bodyOffset() + SPEC.layers() > SPEC.maxHeightFromTrackBase()) {
            throw new IllegalStateException("Body outside track clearance");
        }
        var paint = SPEC.paintOrder();
        if (paint.size() != 16
                || !paint.getFirst().equals("cyan")
                || !new HashSet<>(paint)
                        .equals(
                                Arrays.stream(DyeColor.values())
                                        .map(DyeColor::getName)
                                        .collect(Collectors.toSet()))) {
            throw new IllegalStateException("Expected 16 train colours starting with cyan");
        }
        DoorZone doors = SPEC.doorZone();
        if (doors.platformHeight() != SPEC.bodyOffset() + 1
                || doors.openingHeight() != 2
                || doors.endMargin() < 2
                || doors.endMargin() >= LENGTH / 2) {
            throw new IllegalStateException("Door zone incompatible with floor or Create doors");
        }
        for (Profile profile : SPEC.profiles().values()) {
            for (int row : profile.doors()) {
                if (!allowsDoor(row, 0, doors.platformHeight())) {
                    throw new IllegalStateException(
                            "Door outside station zone at row " + (row + 1));
                }
            }
        }
        int first = doors.endMargin(), last = LENGTH - 1 - first;
        for (Profile profile : SPEC.profiles().values()) {
            if (profile.seatRows() == null) {
                continue;
            }
            int entrance = profile.partition() == null ? first : profile.partition();
            if (profile.partition() != null && profile.driver() >= profile.partition() - 1) {
                throw new IllegalStateException("Cab requires clearance before partition");
            }
            var expected = List.of(entrance, entrance + 1, last - 1, last);
            if (!profile.doors().equals(expected) || profile.seatRows().getFirst() < entrance + 2) {
                throw new IllegalStateException(
                        "Passenger doors must be paired at both ends of the saloon");
            }
        }
        for (Vehicle vehicle : SPEC.vehicles().values()) {
            if (vehicle.zone() != null && !SPEC.connectorZones().containsKey(vehicle.zone())) {
                throw new IllegalStateException("Unknown connector zone " + vehicle.zone());
            }
        }
        for (var pair : SPEC.bogeys().values()) {
            if (pair.size() != 2
                    || pair.get(0) < 0
                    || pair.get(1) >= LENGTH
                    || pair.get(1) <= pair.get(0)
                    || FRONTS.put(pair.get(1) - pair.get(0), pair.get(0)) != null) {
                throw new IllegalStateException("Invalid or ambiguous bogey spacing");
            }
            for (int row : pair) {
                PIVOTS.add(row * WIDTH + CENTER);
            }
        }
    }

    static boolean pivot(int part) {
        return PIVOTS.contains(part);
    }

    // Check an individual opening cell, independent of the selected vehicle profile.
    static boolean allowsDoor(int row, int col, int layerFromTrackBase) {
        DoorZone zone = SPEC.doorZone();
        return (col == 0 || col == WIDTH - 1)
                && row >= zone.endMargin()
                && row < LENGTH - zone.endMargin()
                && layerFromTrackBase >= zone.platformHeight()
                && layerFromTrackBase < zone.platformHeight() + zone.openingHeight();
    }

    // Layer zero is the track, not the body.
    // Eligibility only. A permitted face need not have an installed port or a solid block.
    static boolean allowsConnector(Stock stock, Face face, int row, int col, int layer) {
        String key = SPEC.vehicles().get(stock.id).zone();
        if (key == null
                || col < 0
                || col >= WIDTH
                || layer < 0
                || layer >= SPEC.maxHeightFromTrackBase()) {
            return false;
        }
        Zone zone = SPEC.connectorZones().get(key);
        if (zone.rows() != null && !zone.rows().contains(row)) {
            return false;
        }
        if (row < zone.endMargin() || row >= LENGTH - zone.endMargin()) {
            return false;
        }
        return switch (face) {
            case ROOF -> layer == SPEC.bodyOffset() + stock.top && zone.roofColumns().contains(col);
            case SIDE_LOW_COLUMN -> col == 0 && zone.sideLayersFromTrackBase().contains(layer);
            case SIDE_HIGH_COLUMN ->
                    col == WIDTH - 1 && zone.sideLayersFromTrackBase().contains(layer);
            default -> false;
        };
    }

    private static Spec load() {
        try (var in =
                new InputStreamReader(
                        Objects.requireNonNull(
                                Layout.class.getResourceAsStream("/tsutrains-layout.json")),
                        UTF_8)) {
            return new Gson().fromJson(in, Spec.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
