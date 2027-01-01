package dk.blueprint;

import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import net.minecraft.Util;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Запись страниц и моделей последовательно в пуле ввода-вывода. Индекс публикуется последним. */
final class ClientCatalog {
    private record Entry(UUID id, String name, UUID parent, boolean folder, boolean star,
                         long used, boolean skipAir, UUID blob) {
        static Entry from(CompoundTag row) throws IOException {
            String name = row.getString("name");
            String parent = row.getString("parent");
            boolean folder = row.getBoolean("folder");
            if (!Catalog.valid(name) || !folder && !row.hasUUID("blob")) {
                throw new IOException("Invalid catalog row");
            }
            return new Entry(UUID.fromString(row.getString("id")), name,
                    parent.isEmpty() ? null : UUID.fromString(parent), folder, row.getBoolean("star"),
                    row.getLong("used"), row.getBoolean("skipAir"), folder ? null : row.getUUID("blob"));
        }
    }

    private static CompletableFuture<Void> writes = CompletableFuture.completedFuture(null);
    private static ClientCatalog active;
    private final UUID token;
    private final Path directory;
    private final int total;
    private final List<Entry> entries = new ArrayList<>();
    private int cursor;
    private int downloaded;

    private ClientCatalog(Path directory, CompoundTag message) {
        this.directory = directory;
        token = message.getUUID(CatalogSync.OP);
        total = message.getInt("total");
    }

    static void receive(Path directory, CompoundTag message, Consumer<CompoundTag> send) {
        writes = writes.handleAsync((ignored, previous) -> {
            var reply = new CompoundTag();
            reply.putString("op", CatalogSync.OP);
            reply.putUUID(CatalogSync.OP, message.getUUID(CatalogSync.OP));
            reply.putInt("offset", message.getInt("offset"));
            try {
                if (message.getInt("offset") == 0 && message.contains("entries")) {
                    active = new ClientCatalog(directory, message);
                }
                if (active == null || !active.token.equals(message.getUUID(CatalogSync.OP))
                        || !active.directory.equals(directory)) {
                    return null;
                }
                int next = active.apply(message);
                reply.putInt("index", next);
                if (active.cursor == active.total && next == -1) {
                    active = null;
                }
            } catch (IOException | RuntimeException error) {
                LogUtils.getLogger().warn("Cannot update local blueprint library", error);
                active = null;
                reply.putInt("index", -2);
            }
            send.accept(reply);
            return null;
        }, Util.ioPool());
    }

    static void disconnect() {
        writes = writes.handleAsync((ignored, previous) -> {
            active = null;
            return null;
        }, Util.ioPool());
    }

    private int apply(CompoundTag message) throws IOException {
        if (message.contains("entries")) {
            int offset = message.getInt("offset");
            var rows = message.getList("entries", Tag.TAG_COMPOUND);
            if (total < 0 || total > Catalog.LIMIT || total != message.getInt("total")
                    || offset != entries.size() || cursor != offset
                    || rows.size() != Math.min(Catalog.PAGE, total - offset)) {
                throw new IOException("Invalid catalog page");
            }
            Files.createDirectories(directory);
            for (int i = 0; i < rows.size(); i++) {
                entries.add(Entry.from(rows.getCompound(i)));
            }
        } else {
            var bytes = message.getByteArray("file");
            if (cursor != message.getInt("index") || bytes.length == 0 || bytes.length > CatalogSync.MAX_FILE) {
                throw new IOException("Invalid catalog file");
            }
            var target = model(entries.get(cursor).blob());
            var temp = Files.createTempFile(directory, "model", ".part");
            try {
                Files.write(temp, bytes);
                if (!valid(temp)) {
                    throw new IOException("Invalid model data");
                }
                publish(temp, target);
            } finally {
                Files.deleteIfExists(temp);
            }
            downloaded++;
            cursor++;
        }
        while (cursor < entries.size()) {
            var row = entries.get(cursor);
            if (!row.folder() && !valid(model(row.blob()))) {
                return cursor;
            }
            cursor++;
        }
        if (cursor == total) {
            commit();
        }
        return -1;
    }

    private Path model(UUID blob) {
        return directory.resolve(blob.toString() + ".nbt");
    }

    private static boolean valid(Path path) {
        try {
            if (!Files.isRegularFile(path) || Files.size(path) > CatalogSync.MAX_FILE) {
                return false;
            }
            var data = NbtIo.readCompressed(path, NbtAccounter.create(32L << 20));
            return data.contains("statelist", Tag.TAG_INT_ARRAY) && data.contains("blockstatemap", Tag.TAG_LIST);
        } catch (IOException | RuntimeException error) {
            return false;
        }
    }

    private static void publish(Path temp, Path target) throws IOException {
        Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    private void commit() throws IOException {
        var temp = Files.createTempFile(directory, "index", ".part");
        try {
            try (var writer = Files.newBufferedWriter(temp)) {
                new GsonBuilder().setPrettyPrinting().create().toJson(entries, writer);
            }
            publish(temp, directory.resolve("index.json"));
        } finally {
            Files.deleteIfExists(temp);
        }
        BlueprintLog.debug("local library={} rows={} downloaded={}", directory.getFileName(), total, downloaded);
        var keep = new HashSet<String>();
        for (var entry : entries) {
            if (!entry.folder()) {
                keep.add(entry.blob() + ".nbt");
            }
        }
        try (var files = Files.newDirectoryStream(directory, "*.nbt")) {
            for (var file : files) {
                String name = file.getFileName().toString();
                if (name.matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}\\.nbt") && !keep.contains(name)) {
                    Files.deleteIfExists(file);
                }
            }
        }
    }
}
