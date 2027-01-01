package dk.blueprint;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.*;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** В памяти остаются метаданные. Новый файл модели публикуется до смены ссылки в SavedData. */
final class Catalog extends SavedData {
    static final int LIMIT = 262144, PAGE = 32;
    final Map<String, CompoundTag> rows = new LinkedHashMap<>();
    private final Path dir;
    private long revision;

    @Override
    public void setDirty() {
        revision++;
        super.setDirty();
    }

    long revision() {
        return revision;
    }

    Path modelFile(UUID blob) {
        return dir.resolve(blob + ".nbt");
    }

    private Catalog(Path dir) {
        this.dir = dir;
    }

    static Catalog get(MinecraftServer server, UUID id) {
        Path dir =
                server.getWorldPath(LevelResource.ROOT)
                        .resolve("blueprint_gadget")
                        .resolve(id.toString());
        return server.overworld()
                .getDataStorage()
                .computeIfAbsent(
                        new Factory<>(
                                () -> new Catalog(dir),
                                (tag, provider) -> {
                                    Catalog c = new Catalog(dir);
                                    for (String key : tag.getAllKeys())
                                        if (tag.get(key) instanceof CompoundTag row
                                                && row.contains("name")) c.rows.put(key, row);
                                    return c;
                                },
                                null),
                        "blueprint_" + id);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        rows.forEach((id, row) -> tag.put(id, row.copy()));
        return tag;
    }

    CompoundTag read(CompoundTag row) throws IOException {
        var model = NbtIo.readCompressed(
                dir.resolve(row.getUUID("blob") + ".nbt"), NbtAccounter.create(32L << 20));
        if (model.contains(AreaMask.LEGACY)) {
            if (!GadgetStorage.validModel(model)) throw new IOException("Invalid legacy model");
            AreaMask.of(model).migrate(model);
        }
        return model;
    }

    void store(CompoundTag row, CompoundTag model) throws IOException {
        Files.createDirectories(dir);
        UUID id = UUID.randomUUID();
        Path tmp = Files.createTempFile(dir, "model", ".tmp");
        try {
            NbtIo.writeCompressed(model, tmp);
            Files.move(tmp, dir.resolve(id + ".nbt"), StandardCopyOption.ATOMIC_MOVE);
            row.putUUID("blob", id);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    boolean folder(String id) {
        return id.isEmpty() || rows.containsKey(id) && rows.get(id).getBoolean("folder");
    }

    CompoundTag named(String parent, String name) {
        for (var row : rows.values())
            if (parent.equals(row.getString("parent"))
                    && name.equalsIgnoreCase(row.getString("name"))) return row;
        return null;
    }

    static boolean valid(String name) {
        return name.length() <= 128
                && name.chars().noneMatch(Character::isISOControl)
                && name.codePoints()
                        .anyMatch(
                                c ->
                                        !Character.isWhitespace(c)
                                                && !Character.isSpaceChar(c)
                                                && Character.getType(c) != Character.FORMAT);
    }

    CompoundTag create(String parent, String name, boolean folder) {
        if (rows.size() >= LIMIT || !valid(name) || !folder(parent) || named(parent, name) != null)
            return null;
        return newRow(parent, name, folder);
    }

    static CompoundTag newRow(String parent, String name, boolean folder) {
        var row = new CompoundTag();
        row.putString("id", UUID.randomUUID().toString());
        row.putString("parent", parent);
        row.putString("name", name);
        row.putBoolean("folder", folder);
        return row;
    }

    boolean move(CompoundTag row, String parent) {
        if (!folder(parent) || named(parent, row.getString("name")) != null) return false;
        for (String p = parent; !p.isEmpty(); p = rows.get(p).getString("parent"))
            if (row == rows.get(p)) return false;
        row.putString("parent", parent);
        return true;
    }

    void page(CompoundTag req, CompoundTag out) {
        new CatalogPage(this).page(req, out);
    }
}
