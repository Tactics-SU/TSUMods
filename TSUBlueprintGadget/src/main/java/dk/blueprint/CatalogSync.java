package dk.blueprint;

import com.mojang.logging.LogUtils;
import net.minecraft.Util;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** Только сервер выбирает предмет и версии файлов. Клиент отвечает индексом внутри выданной страницы. */
final class CatalogSync {
    static final String OP = "catalogSync";
    static final int MAX_FILE = 1_800_000;
    private static final Map<ServerPlayer, CatalogSync> PLAYERS = new HashMap<>();
    private final Map<UUID, Held> held = new HashMap<>();
    private final Map<UUID, Snapshot> pending = new LinkedHashMap<>();
    private Snapshot current;
    private UUID token;
    private int offset;
    private int last;
    private int waiting;
    private CompletableFuture<byte[]> reading;

    private record Snapshot(UUID id, Catalog catalog, List<CompoundTag> rows) {}
    private record Held(Catalog catalog, long revision) {}

    static void clear() {
        PLAYERS.clear();
    }

    static void tick(ServerTickEvent.Post event) {
        var online = event.getServer().getPlayerList();
        PLAYERS.keySet().removeIf(p -> online.getPlayer(p.getUUID()) != p);
        for (var player : online.getPlayers()) {
            if (player.isSpectator() || !player.isAlive() || player.connection == null
                    || !player.connection.isAcceptingMessages()
                    || !NetworkRegistry.hasChannel(player.connection, Blueprint.Response.TYPE.id())) {
                PLAYERS.remove(player);
                continue;
            }
            var sync = PLAYERS.get(player);
            if (sync == null && !player.isHolding(s -> s.getItem() instanceof Blueprint.Gadget)) {
                continue;
            }
            PLAYERS.computeIfAbsent(player, p -> new CatalogSync()).update(player);
        }
    }

    // Учитываем изменения до смены слота в том же тике.
    static void changed(ServerPlayer player) {
        if (player.isAlive() && !player.isSpectator()
                && player.isHolding(s -> s.getItem() instanceof Blueprint.Gadget)) {
            PLAYERS.computeIfAbsent(player, p -> new CatalogSync()).observe(player);
        }
    }

    private void observe(ServerPlayer player) {
        UUID first = null;
        UUID second = null;
        for (var stack : player.getHandSlots()) {
            if (stack.getItem() instanceof Blueprint.Gadget) {
                var id = GadgetCopy.libraryId(stack);
                if (first == null) {
                    first = id;
                } else {
                    second = id;
                }
                var previous = held.get(id);
                var catalog = previous == null ? Catalog.get(player.server, id) : previous.catalog();
                long revision = catalog.revision();
                if (previous == null || previous.revision() != revision) {
                    held.put(id, new Held(catalog, revision));
                    // Файлы версий неизменяемы. После передачи предмета читаем только зафиксированные ссылки.
                    var rows = catalog.rows.values().stream().map(CompoundTag::copy).toList();
                    pending.put(id, new Snapshot(id, catalog, rows));
                }
            }
        }
        var iterator = held.keySet().iterator();
        while (iterator.hasNext()) {
            var id = iterator.next();
            if (!id.equals(first) && !id.equals(second)) {
                iterator.remove();
            }
        }
    }

    private void update(ServerPlayer player) {
        observe(player);
        if (current != null && pending.containsKey(current.id())) {
            current = null;
            reading = null;
        }
        if (current == null && !pending.isEmpty()) {
            current = pending.remove(pending.keySet().iterator().next());
            token = UUID.randomUUID();
            offset = 0;
            sendPage(player);
        } else if (current != null && reading != null && reading.isDone()) {
            try {
                var message = header();
                message.putInt("index", last);
                message.putByteArray("file", reading.join());
                send(player, message);
            } catch (CompletionException error) {
                LogUtils.getLogger().warn("Cannot read blueprint mirror file", error);
                failed();
            }
            reading = null;
        } else if (current != null && ++waiting > 1200) {
            failed();
        }
        if (held.isEmpty() && current == null && pending.isEmpty()) {
            PLAYERS.remove(player);
        }
    }

    private void failed() {
        BlueprintLog.debug("sync interrupted library={} page={}", current.id(), offset);
        current = null;
        reading = null;
    }

    private CompoundTag header() {
        var message = new CompoundTag();
        message.putUUID(OP, token);
        message.putUUID("library", current.id());
        message.putInt("offset", offset);
        return message;
    }

    private void sendPage(ServerPlayer player) {
        last = offset - 1;
        var message = header();
        var rows = new ListTag();
        int end = Math.min(offset + Catalog.PAGE, current.rows().size());
        for (int i = offset; i < end; i++) {
            rows.add(current.rows().get(i));
        }
        message.put("entries", rows);
        message.putInt("total", current.rows().size());
        send(player, message);
    }

    private void send(ServerPlayer player, CompoundTag message) {
        waiting = 0;
        PacketDistributor.sendToPlayer(player, new Blueprint.Response(message));
    }

    static void accept(ServerPlayer player, CompoundTag request) {
        var sync = PLAYERS.get(player);
        if (sync != null && sync.current != null && sync.reading == null && request.hasUUID(OP)
                && sync.token.equals(request.getUUID(OP)) && sync.offset == request.getInt("offset")) {
            sync.next(player, request.getInt("index"));
        }
    }

    private void next(ServerPlayer player, int index) {
        if (index == -2) {
            BlueprintLog.debug("client could not save library={}", current.id());
            current = null;
            return;
        }
        if (index == -1) {
            offset += Catalog.PAGE;
            if (offset >= current.rows().size()) {
                BlueprintLog.debug("sync complete library={} rows={}", current.id(), current.rows().size());
                current = null;
            } else {
                sendPage(player);
            }
            return;
        }
        if (index <= last || index >= offset + Catalog.PAGE || index >= current.rows().size()) {
            return;
        }
        var row = current.rows().get(index);
        if (!row.getBoolean("folder") && row.hasUUID("blob")) {
            last = index;
            var path = current.catalog().modelFile(row.getUUID("blob"));
            reading = CompletableFuture.supplyAsync(() -> read(path), Util.ioPool());
        }
    }

    private static byte[] read(Path path) {
        try {
            if (Files.size(path) > MAX_FILE) {
                throw new IOException("Oversized blueprint file");
            }
            return Files.readAllBytes(path);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }
}
