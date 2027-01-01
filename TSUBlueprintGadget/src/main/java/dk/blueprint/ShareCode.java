package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.GadgetUtils;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Формат BP1 передаёт ограниченную палитру и индексы без произвольного NBT и UUID мира. */
record ShareCode(String name, CompoundTag data) {
    static final int MAX = 24000;
    static final String PREFIX = "BP1:";
    private static final int CELLS = 100000, STATES = 1024, RAW = 600000;

    static boolean looksLike(String text) {
        return text.length() <= MAX
                && text.startsWith(PREFIX)
                && text.length() > PREFIX.length()
                && text.substring(PREFIX.length()).matches("[A-Za-z0-9_-]+");
    }

    private static void require(boolean valid) throws IOException {
        if (!valid) throw new IOException("Invalid or oversized blueprint code");
    }

    private static int volume(BlockPos a, BlockPos b) throws IOException {
        long size = 1;
        for (var axis : net.minecraft.core.Direction.Axis.values()) {
            int from = a.get(axis), to = b.get(axis);
            require(from >= -512 && to <= 512 && from <= to && to - from <= 500);
            size *= to - from + 1;
        }
        require(size <= CELLS);
        return (int) size;
    }

    static final class UnsupportedBlock extends IOException {
        final String id;

        UnsupportedBlock(BlockState state) {
            id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        }
    }

    private static void check(BlockState state, Level level) throws IOException {
        if (state.isAir()) {
            return;
        }
        boolean valid = GadgetUtils.isValidBlockState(state, level, BlockPos.ZERO) || PairedBlocks.supported(state);
        boolean hasItem = state == Blocks.WATER.defaultBlockState()
                || !state.getBlock().asItem().getDefaultInstance().isEmpty();
        if (!valid || !hasItem) {
            throw new UnsupportedBlock(state);
        }
    }

    byte[] raw(Level level) throws IOException {
        var a = BG2Data.readBlockPos(data, "startpos");
        var b = BG2Data.readBlockPos(data, "endpos");
        var indices = data.getIntArray("statelist");
        var states =
                StatePos.getBlockStateMapFromNBT(data.getList("blockstatemap", Tag.TAG_COMPOUND));
        require(
                Catalog.valid(name)
                        && indices.length == volume(a, b)
                        && !states.isEmpty()
                        && states.size() <= STATES);
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            out.writeUTF(name);
            for (var pos : List.of(a, b)) {
                out.writeShort(pos.getX());
                out.writeShort(pos.getY());
                out.writeShort(pos.getZ());
            }
            out.writeShort(states.size());
            for (var state : states) {
                check(state, level);
                String value = BlockStateParser.serialize(state);
                require(value.length() <= 1024);
                out.writeUTF(value);
            }
            for (int id : indices) {
                require(id >= 0 && id < states.size());
                out.writeShort(id);
            }
            if (data.contains(FillCell.KEY)) {
                byte[] fill = data.getByteArray(FillCell.KEY);
                out.writeInt(0x46494C4C);
                out.writeInt(fill.length);
                out.write(fill);
                if (data.contains(FillCell.OCCUPIED)) {
                    byte[] occupied = data.getByteArray(FillCell.OCCUPIED);
                    out.writeInt(0x434C4144); // CLAD
                    out.writeInt(occupied.length);
                    out.write(occupied);
                }
            }
            if (data.contains(DecorData.KEY)) {
                byte[] decor = data.getByteArray(DecorData.KEY);
                out.writeInt(0x4445434F); // DECO, перед необязательной секцией RAIL
                out.writeInt(decor.length);
                out.write(decor);
            }
            if (data.contains(RailPlan.KEY)) {
                out.writeInt(0x5241494C); // RAIL, optional extension after the dense block array
                out.write(data.getByteArray(RailPlan.KEY));
            }
            require(out.size() <= RAW);
        }
        return bytes.toByteArray();
    }

    String encode(Level level) throws IOException {
        String text = compress(raw(level));
        require(text.length() <= MAX);
        return text;
    }

    String exportCode(Level level) throws IOException {
        byte[] body = raw(level);
        String text = compress(body);
        return text.length() <= MAX ? text : FolderCode.single(name, body);
    }

    private static String compress(byte[] body) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var compressed = new DeflaterOutputStream(bytes)) {
            compressed.write(body);
        }
        String text =
                PREFIX
                        + Base64.getUrlEncoder()
                                .withoutPadding()
                                .encodeToString(bytes.toByteArray());
        return text;
    }

    static ShareCode decode(String text, Level level) throws IOException {
        require(looksLike(text));
        var inflater = new Inflater();
        try {
            byte[] compressed = Base64.getUrlDecoder().decode(text.substring(PREFIX.length()));
            inflater.setInput(compressed);
            var buffer = new byte[RAW + 1];
            int count = inflater.inflate(buffer);
            require(inflater.finished() && inflater.getRemaining() == 0 && count <= RAW);
            return parse(Arrays.copyOf(buffer, count), level);
        } catch (IllegalArgumentException | DataFormatException ex) {
            throw new IOException("Invalid compression", ex);
        } finally {
            inflater.end();
        }
    }

    static ShareCode parse(byte[] raw, Level level) throws IOException {
        require(raw.length <= RAW);
        try {
            var in = new DataInputStream(new ByteArrayInputStream(raw));
            String name = in.readUTF();
            require(Catalog.valid(name));
            var a = new BlockPos(in.readShort(), in.readShort(), in.readShort());
            var b = new BlockPos(in.readShort(), in.readShort(), in.readShort());
            int size = volume(a, b), palette = in.readUnsignedShort();
            require(palette > 0 && palette <= STATES);
            var states = new ArrayList<BlockState>();
            var blocks = level.registryAccess().lookupOrThrow(Registries.BLOCK);
            for (int i = 0; i < palette; i++) {
                String value = in.readUTF();
                require(value.length() <= 1024);
                var state = BlockStateParser.parseForBlock(blocks, value, false).blockState();
                require(value.equals(BlockStateParser.serialize(state)));
                check(state, level);
                states.add(state);
            }
            require(in.available() >= 2 * size);
            var ids = new int[size];
            boolean solid = false;
            for (int i = 0; i < size; i++) {
                ids[i] = in.readUnsignedShort();
                require(ids[i] < palette);
                solid |= !states.get(ids[i]).isAir();
            }
            require(solid);
            var data = new CompoundTag();
            data.put("startpos", BG2Data.writeBlockPos(a));
            data.put("endpos", BG2Data.writeBlockPos(b));
            data.put("blockstatemap", StatePos.getBlockStateNBT(states));
            data.putIntArray("statelist", ids);
            if (in.available() > 0) {
                in.mark(4);
                if (in.readInt() == 0x46494C4C) {
                    int length = in.readInt();
                    require(length > 0 && length <= (size + 7) / 8 && length <= in.available());
                    data.putByteArray(FillCell.KEY, in.readNBytes(length));
                    var markers = java.util.BitSet.valueOf(data.getByteArray(FillCell.KEY));
                    require(markers.length() <= size);
                    if (in.available() > 0) {
                        in.mark(4);
                        if (in.readInt() == 0x434C4144) {
                            int bytes = in.readInt();
                            require(bytes > 0 && bytes <= length && bytes <= in.available());
                            var occupied = java.util.BitSet.valueOf(in.readNBytes(bytes));
                            require(!occupied.isEmpty() && occupied.stream().allMatch(markers::get));
                            data.putByteArray(FillCell.OCCUPIED, occupied.toByteArray());
                        } else in.reset();
                    }
                    FillPlan.importMarkers(data);
                    var plan = FillPlan.read(data);
                    require(plan.cells().cardinality() == markers.cardinality() && !markers.isEmpty() && plan.allowed(level));
                } else in.reset();
            }
            if (in.available() > 0) {
                in.mark(4);
                if (in.readInt() == 0x4445434F) {
                    int length = in.readInt();
                    require(length > 0 && length <= in.available());
                    var cells = BG2Data.statePosListFromNBTMapArray(data);
                    DecorData.decode(in.readNBytes(length), cells, true);
                    DecorData.save(cells, data);
                } else in.reset();
            }
            if (in.available() > 0) {
                require(Rails.enabled() && in.readInt() == 0x5241494C);
                var cells = BG2Data.statePosListFromNBTMapArray(data);
                var decoded = RailPlan.decode(in.readAllBytes(), cells);
                RailPlan.save(decoded, data);
            }
            require(data.sizeInBytes() <= 1500000);
            return new ShareCode(name, data);
        } catch (IllegalArgumentException | CommandSyntaxException ex) {
            throw new IOException("Invalid blueprint code", ex);
        }
    }
}
