package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.context.ItemActionContext;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.io.*;
import java.util.*;

/** Разреженная таблица по относительным координатам. Индексы BG2 меняются при повороте. */
public final class DecorData {
    static final String KEY = "blueprint_decor_v1";
    private static final int MAX_BYTES = 1_500_000;

    public static void capture(ItemActionContext context, ItemStack stack) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        var data = BG2Data.get(player.server.overworld());
        var cells = data.getCopyPasteList(GadgetNBT.getUUID(stack), false);
        if (cells == null) return;
        var origin = GadgetNBT.getCopyStartPos(stack);
        if (context.stack().getItem() instanceof Blueprint.Gadget) PairedBlocks.capture(player, origin, cells);
        for (int i = 0; i < cells.size(); i++) {
            var cell = cells.get(i);
            if (!cell.state.hasBlockEntity()) continue;
            var entity = player.level().getBlockEntity(origin.offset(cell.pos));
            cells.set(i, DecorCell.read(cell, entity, player));
        }
    }

    public static void rotate(List<StatePos> original, List<StatePos> rotated) {
        var byPos = new HashMap<BlockPos, DecorCell>();
        for (var cell : original)
            if (cell instanceof DecorCell d) byPos.put(d.pos.rotate(Rotation.CLOCKWISE_90), d);
        if (byPos.isEmpty()) return;
        rotated.replaceAll(cell -> {
            var d = byPos.get(cell.pos);
            return d == null ? cell : d.rotate(cell);
        });
    }

    public static void save(List<StatePos> cells, CompoundTag tag) {
        if (cells == null || tag == null) return;
        int count = 0;
        for (var cell : cells) if (cell instanceof DecorCell) count++;
        if (count == 0) return;
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            out.writeInt(count);
            var palette = new HashMap<BlockState, String>();
            for (var cell : cells) {
                if (!(cell instanceof DecorCell d)) continue;
                out.writeLong(d.pos.asLong());
                if (!d.parts.isEmpty()) {
                    out.writeByte(2);
                    out.writeByte(d.parts.size());
                    for (var entry : new TreeMap<>(d.parts).entrySet()) {
                        out.writeUTF(entry.getKey().toString());
                        out.writeUTF(BuiltInRegistries.BLOCK.getKey(entry.getValue()).toString());
                    }
                    continue;
                }
                boolean styled = !d.front.equals(SignFinish.PLAIN) || !d.back.equals(SignFinish.PLAIN);
                out.writeByte(styled ? 3 : d.lines.isEmpty() ? 0 : 1);
                if (styled) {
                    out.writeByte(d.front.encode());
                    out.writeByte(d.back.encode());
                }
                if (d.lines.isEmpty()) {
                    out.writeUTF(palette.computeIfAbsent(d.first, BlockStateParser::serialize));
                    out.writeUTF(palette.computeIfAbsent(d.second, BlockStateParser::serialize));
                } else for (var line : d.lines) out.writeUTF(line);
            }
            tag.putByteArray(KEY, bytes.toByteArray());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static void load(CompoundTag tag, ArrayList<StatePos> cells) {
        if (!tag.contains(KEY)) return;
        try {
            decode(tag.getByteArray(KEY), cells, false);
        } catch (IOException invalid) {
            // Старый мир или повреждённое расширение: сохраняем обычную модель BG2.
        }
    }

    static void decode(byte[] bytes, ArrayList<StatePos> cells, boolean strict) throws IOException {
        if (bytes.length > MAX_BYTES) throw new IOException("Oversized decor");
        var in = new DataInputStream(new ByteArrayInputStream(bytes));
        int count = in.readInt();
        if (count <= 0 || count > cells.size()) throw new IOException("Bad decor count");
        var indices = new HashMap<BlockPos, Integer>();
        for (int i = 0; i < cells.size(); i++) {
            var cell = cells.get(i);
            if (cell.state.hasBlockEntity()) indices.put(cell.pos, i);
        }
        var palette = new HashMap<String, BlockState>();
        var changes = new HashMap<Integer, DecorCell>();
        for (int i = 0; i < count; i++) {
            var index = indices.remove(BlockPos.of(in.readLong()));
            var cell = index == null ? null : cells.get(index);
            var lines = new ArrayList<String>();
            var a = DecorCell.EMPTY;
            var b = DecorCell.EMPTY;
            boolean valid;
            int kind = in.readUnsignedByte();
            if (kind == 2) {
                int size = in.readUnsignedByte();
                if (size == 0 || size > 16) throw new IOException("Invalid Domum part count");
                var parts = new HashMap<ResourceLocation, Block>();
                for (int j = 0; j < size; j++) {
                    var slot = ResourceLocation.tryParse(in.readUTF());
                    var material = ResourceLocation.tryParse(in.readUTF());
                    if (slot == null || material == null || slot.toString().length() > 256
                            || material.toString().length() > 256 || !BuiltInRegistries.BLOCK.containsKey(material)
                            || parts.put(slot, BuiltInRegistries.BLOCK.get(material)) != null)
                        throw new IOException("Invalid Domum material");
                }
                if (cell != null && DecorCell.domum(cell.state) && DomumDecor.valid(cell.state, parts))
                    changes.put(index, new DecorCell(cell, parts));
                else if (strict) throw new IOException("Invalid Domum target");
                continue;
            }
            if (kind > 3) throw new IOException("Invalid decor type");
            var front = kind == 3 ? SignFinish.decode(in.readUnsignedByte()) : SignFinish.PLAIN;
            var back = kind == 3 ? SignFinish.decode(in.readUnsignedByte()) : SignFinish.PLAIN;
            if (kind == 1 || kind == 3) {
                for (int j = 0; j < 8; j++) {
                    var line = in.readUTF();
                    if (line.length() > 384) throw new IOException("Sign line too long");
                    lines.add(line);
                }
                valid = cell != null && cell.state.getBlock() instanceof SignBlock;
            } else {
                a = material(in.readUTF(), palette);
                b = material(in.readUTF(), palette);
                valid = cell != null && ((!a.isAir() || !b.isAir())
                        && DecorCell.framed(cell.state) && FrameDecor.valid(a) && FrameDecor.valid(b)
                        || !a.isAir() && b.isAir() && DecorCell.copycat(cell.state));
            }
            if (valid) changes.put(index, new DecorCell(cell, a, b, lines, front, back));
            else if (strict) throw new IOException("Invalid decor target");
        }
        if (in.available() != 0) throw new IOException("Trailing decor data");
        changes.forEach(cells::set);
    }

    private static BlockState material(String value, Map<String, BlockState> palette) throws IOException {
        if (palette.containsKey(value)) return palette.get(value);
        if (value.length() > 1024 || palette.size() >= 4096) throw new IOException("Decor palette");
        try {
            var state = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), value, false)
                    .blockState();
            if (!BlockStateParser.serialize(state).equals(value)
                    || (!state.isAir() && (!(state.getBlock().asItem() instanceof BlockItem item)
                    || item.getBlock() != state.getBlock()))) throw new IOException("Invalid finish");
            palette.put(value, state);
            return state;
        } catch (CommandSyntaxException e) {
            throw new IOException("Unknown finish", e);
        }
    }
}
