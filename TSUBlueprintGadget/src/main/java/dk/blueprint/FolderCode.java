package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.Level;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Parent indices refer only to earlier directories. Model bodies use the BP1 whitelist. */
final class FolderCode {
    static final String PREFIX = "BPF1:";
    static final int MAX = 1_000_000, PART = 24_000;
    private static final int LIMIT = 512, RAW = 8_000_000, CELLS = 1_000_000;
    private record Entry(int parent, String name, CompoundTag model) {}
    private final List<Entry> entries = new ArrayList<>();
    final UUID ticket = UUID.randomUUID();

    static boolean accepts(String text) {
        return ShareCode.looksLike(text) || text.length() <= MAX && text.startsWith(PREFIX)
                && text.length() > PREFIX.length() && text.substring(PREFIX.length()).matches("[A-Za-z0-9_-]+");
    }

    private static void check(boolean ok) throws IOException {
        if (!ok) throw new IOException("Invalid or oversized folder");
    }

    static String single(String name, byte[] body) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(new DeflaterOutputStream(bytes))) {
            out.writeShort(-1);
            out.writeUTF(name);
            out.writeInt(0);
            out.writeShort(0);
            out.writeUTF(name);
            out.writeInt(body.length);
            out.write(body);
        }
        return encodedText(bytes);
    }

    static String encode(Catalog catalog, CompoundTag root, Level level, CompoundTag response) throws IOException {
        check(root != null && root.getBoolean("folder"));
        var children = new HashMap<String, List<CompoundTag>>();
        for (var row : catalog.rows.values())
            children.computeIfAbsent(row.getString("parent"), k -> new ArrayList<>()).add(row);
        record Node(int parent, CompoundTag row) {}
        var stack = new ArrayDeque<Node>();
        stack.push(new Node(-1, root));
        int count = 0, cells = 0;
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(new DeflaterOutputStream(bytes))) {
            while (!stack.isEmpty()) {
                var node = stack.pop();
                var row = node.row();
                int index = count++;
                check(count <= LIMIT && Catalog.valid(row.getString("name")));
                out.writeShort(node.parent());
                out.writeUTF(row.getString("name"));
                if (row.getBoolean("folder")) {
                    out.writeInt(0);
                    var list = children.getOrDefault(row.getString("id"), List.of());
                    check(count + stack.size() + list.size() <= LIMIT);
                    for (var child : list.reversed()) stack.push(new Node(index, child));
                } else {
                    var model = catalog.read(row);
                    check(GadgetStorage.validModel(model));
                    cells += model.getIntArray("statelist").length;
                    check(cells <= CELLS);
                    if (model.contains(LootCell.KEY)) response.putBoolean("localLoot", true);
                    if (model.contains(AreaMask.AIR) || model.contains(AreaMask.KEY) || model.contains(FillPlan.KEY))
                        model = BG2Data.statePosListToNBTMapArray(AreaMask.working(model));
                    byte[] body = new ShareCode(row.getString("name"), model).raw(level);
                    out.writeInt(body.length);
                    out.write(body);
                }
                check(out.size() <= RAW && bytes.size() <= MAX);
            }
        }
        return encodedText(bytes);
    }

    private static String encodedText(ByteArrayOutputStream bytes) throws IOException {
        String text = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray());
        check(text.length() <= MAX);
        return text;
    }

    static FolderCode decode(String text, Level level, CompoundTag response) throws IOException {
        check(text.startsWith(PREFIX) && accepts(text));
        var inflater = new Inflater();
        try {
            inflater.setInput(Base64.getUrlDecoder().decode(text.substring(PREFIX.length())));
            var raw = new ByteArrayOutputStream();
            var block = new byte[16384];
            while (!inflater.finished()) {
                int n = inflater.inflate(block);
                check(n > 0 && raw.size() + n <= RAW);
                raw.write(block, 0, n);
            }
            check(inflater.getRemaining() == 0);
            return parse(new DataInputStream(new ByteArrayInputStream(raw.toByteArray())), level, response);
        } catch (IllegalArgumentException | DataFormatException ex) {
            throw new IOException("Invalid folder compression", ex);
        } finally {
            inflater.end();
        }
    }

    private static FolderCode parse(DataInputStream in, Level level, CompoundTag response) throws IOException {
        var folder = new FolderCode();
        var rows = new ListTag();
        var names = new HashMap<Integer, Set<String>>();
        int cells = 0, memory = 0;
        while (in.available() > 0) {
            int index = rows.size(), parent = in.readShort();
            String name = in.readUTF();
            int length = in.readInt();
            check(index < LIMIT && length >= 0 && length <= in.available() && Catalog.valid(name));
            check(index == 0 ? parent == -1 && length == 0
                    : parent >= 0 && parent < index && folder.entries.get(parent).model == null);
            check(names.computeIfAbsent(parent, k -> new TreeSet<>(String.CASE_INSENSITIVE_ORDER)).add(name));
            CompoundTag model = null;
            if (length > 0) {
                try {
                    var code = ShareCode.parse(in.readNBytes(length), level);
                    check(name.equals(code.name()));
                    model = code.data();
                } catch (IOException ex) {
                    response.putString("failedModel", name);
                    throw ex;
                }
                cells += model.getIntArray("statelist").length;
                memory += model.sizeInBytes();
                check(cells <= CELLS && memory <= 16_000_000);
            }
            folder.entries.add(new Entry(parent, name, model));
            var row = new CompoundTag();
            row.putString("name", name);
            row.putBoolean("folder", model == null);
            row.putInt("depth", index == 0 ? 0 : rows.getCompound(parent).getInt("depth") + 1);
            rows.add(row);
        }
        check(!rows.isEmpty());
        response.put("bundle", rows);
        response.putUUID("ticket", folder.ticket);
        return folder;
    }

    CompoundTag preview(int index) {
        return index >= 0 && index < entries.size() ? entries.get(index).model : null;
    }

    String save(Catalog catalog, String parent, int[] selected) throws IOException {
        check(catalog.folder(parent) && selected.length <= entries.size());
        var keep = new BitSet();
        for (int i : selected) {
            check(preview(i) != null && !keep.get(i));
            keep.set(i);
        }
        // A complete import also reproduces empty directories.
        if (entries.stream().filter(e -> e.model != null).count() == selected.length)
            keep.set(0, entries.size());
        for (int i = entries.size() - 1; i > 0; i--)
            if (keep.get(i)) keep.set(entries.get(i).parent);
        check(keep.get(0) && catalog.rows.size() + keep.cardinality() <= Catalog.LIMIT);
        var staged = new LinkedHashMap<String, CompoundTag>();
        var ids = new String[entries.size()];
        String root = entries.getFirst().name;
        var taken = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        for (var row : catalog.rows.values())
            if (parent.equals(row.getString("parent"))) taken.add(row.getString("name"));
        String unique = root;
        for (int n = 2; taken.contains(unique); n++) {
            String suffix = " (" + n + ")";
            int end = Math.min(root.length(), 128 - suffix.length());
            if (Character.isHighSurrogate(root.charAt(end - 1))) end--;
            unique = root.substring(0, end) + suffix;
        }
        for (int i = keep.nextSetBit(0); i >= 0; i = keep.nextSetBit(i + 1)) {
            var entry = entries.get(i);
            var row = Catalog.newRow(i == 0 ? parent : ids[entry.parent], i == 0 ? unique : entry.name, entry.model == null);
            ids[i] = row.getString("id");
            if (entry.model != null) catalog.store(row, entry.model);
            staged.put(ids[i], row);
        }
        catalog.rows.putAll(staged);
        catalog.setDirty();
        return ids[0];
    }
}
