package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

final class MirrorSmoke {
    private static volatile UUID library;
    private static volatile UUID blob;
    private static volatile UUID untouched;
    private static ItemStack tool;
    private static CompoundTag row;
    private static long modified;

    static void run(Minecraft mc) {
        try {
            step(mc);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private static void step(Minecraft mc) throws IOException {
        var server = mc.getSingleplayerServer();
        var playerId = mc.player.getUUID();
        if (ClientSmoke.stage == 1) {
            ClientSmoke.stage++;
            server.execute(() -> {
                var player = server.getPlayerList().getPlayer(playerId);
                tool = new ItemStack(BuiltInRegistries.ITEM.get(
                        ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
                var id = GadgetNBT.getUUID(tool);
                var other = new ItemStack(tool.getItem());
                untouched = GadgetNBT.getUUID(other);
                player.getInventory().setItem(7, other);
                var catalog = Catalog.get(server, id);
                for (int i = 0; i < Catalog.PAGE; i++) {
                    var folder = catalog.create("", "Папка " + i, true);
                    catalog.rows.put(folder.getString("id"), folder);
                }
                row = catalog.create("", "Вокзал", false);
                var cells = new ArrayList<>(List.of(new StatePos(Blocks.BRICKS.defaultBlockState(), BlockPos.ZERO)));
                try {
                    catalog.store(row, BG2Data.statePosListToNBTMapArray(cells));
                } catch (IOException error) {
                    throw new UncheckedIOException(error);
                }
                catalog.rows.put(row.getString("id"), row);
                catalog.setDirty();
                blob = row.getUUID("blob");
                library = id;
                player.setItemInHand(InteractionHand.MAIN_HAND, tool);
            });
            return;
        }
        if (library == null) {
            return;
        }
        var dir = ClientKeys.libraryDirectory(mc, library);
        if (Files.exists(ClientKeys.libraryDirectory(mc, untouched))) {
            throw new AssertionError("unheld gadget mirrored");
        }
        var index = dir.resolve("index.json");
        var model = dir.resolve(blob + ".nbt");
        if (!Files.isRegularFile(index)) {
            return;
        }
        var list = Files.readString(index);
        switch (ClientSmoke.stage) {
            case 2 -> {
                if (!list.contains("Вокзал") || !list.contains("Папка 31") || !Files.exists(model)) {
                    throw new AssertionError("incomplete mirror");
                }
                modified = Files.getLastModifiedTime(model).toMillis();
                server.execute(() -> {
                    row.putString("name", "Переезд");
                    row.putBoolean("star", true);
                    Catalog.get(server, library).setDirty();
                });
            }
            case 3 -> {
                if (!list.contains("Переезд")) {
                    return;
                }
                if (modified != Files.getLastModifiedTime(model).toMillis()) {
                    throw new AssertionError("unchanged blob downloaded");
                }
                server.execute(() -> {
                    var player = server.getPlayerList().getPlayer(playerId);
                    row.putString("name", "Последняя версия");
                    Catalog.get(server, library).setDirty();
                    CatalogSync.changed(player);
                    player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                    row.putString("name", "Новый владелец");
                    Catalog.get(server, library).setDirty();
                });
            }
            case 4 -> {
                if (list.contains("Переезд")) {
                    return;
                }
                if (!list.contains("Последняя версия")) {
                    throw new AssertionError("updated after handoff");
                }
                Files.writeString(model, "corrupt");
                server.execute(() -> server.getPlayerList().getPlayer(playerId)
                        .setItemInHand(InteractionHand.OFF_HAND, tool));
            }
            case 5 -> {
                if (!list.contains("Новый владелец")) {
                    return;
                }
                if (Files.size(model) < 10) {
                    throw new AssertionError("model not repaired");
                }
                server.execute(() -> {
                    var catalog = Catalog.get(server, library);
                    catalog.rows.clear();
                    catalog.setDirty();
                });
            }
            case 6 -> {
                if (!list.trim().equals("[]") || Files.exists(model)) {
                    return;
                }
                System.out.println("Blueprint mirror PASSED");
                ClientSmoke.stage = 24;
                return;
            }
            default -> throw new AssertionError("Unexpected mirror step");
        }
        ClientSmoke.stage++;
    }
}
