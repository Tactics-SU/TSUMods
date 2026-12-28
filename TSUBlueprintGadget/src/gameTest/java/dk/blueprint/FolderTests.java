package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.io.*;
import java.util.*;
import java.util.zip.*;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class FolderTests {
    private static CompoundTag row(Catalog c, String parent, String name, boolean folder) {
        var row = c.create(parent, name, folder);
        c.rows.put(row.getString("id"), row);
        return row;
    }

    @GameTest(template = "empty")
    public static void roundTripFolder(GameTestHelper h) throws Exception {
        var p = BlueprintTests.survival(h, "Folder");
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("blueprint_gadget:blueprint_gadget")));
        p.setItemInHand(InteractionHand.MAIN_HAND, tool);
        var library = new Library(p, tool, 2);
        var c = Catalog.get(p.server, GadgetNBT.getUUID(tool));
        var root = row(c, "", "Канал", true);
        String id = root.getString("id");
        String sub = row(c, id, "Участок", true).getString("id");
        var model = BG2Data.statePosListToNBTMapArray(new ArrayList<>(List.of(
                new StatePos(Blocks.STONE.defaultBlockState(), new BlockPos(-1, 0, 0)),
                new StatePos(Blocks.WATER.defaultBlockState(), BlockPos.ZERO))));
        var bits = new BitSet();
        bits.set(0);
        new FillPlan(bits, Blocks.STONE).write(model);
        c.store(row(c, sub, "Первый", false), model);
        c.store(row(c, sub, "Второй", false), model);
        row(c, id, "Пусто", true);
        var req = new CompoundTag();
        req.putString("id", id);
        var out = new CompoundTag();
        h.assertTrue(library.apply(p, req, out, "shareFolder"), "export");
        String text = new String(out.getByteArray("folderCode"), java.nio.charset.StandardCharsets.US_ASCII);
        req.putString("code", text.substring(0, text.length() - 3));
        h.assertTrue(!library.apply(p, req, new CompoundTag(), "pasteFolder") && c.rows.size() == 5, "truncated");
        for (boolean all : new boolean[]{true, false}) {
            req.putString("code", text);
            out = new CompoundTag();
            h.assertTrue(library.apply(p, req, out, "pasteFolder"), "decode");
            req.putUUID("ticket", out.getUUID("ticket"));
            req.putInt("index", 2);
            out = new CompoundTag();
            h.assertTrue(library.apply(p, req, out, "folderPreview"), "preview");
            h.assertTrue(FillPlan.read(out.getCompound("data")).cells().get(0), "marker");
            req.putIntArray("selected", all ? new int[]{2, 3} : new int[]{3});
            h.assertTrue(library.apply(p, req, out, "saveFolder"), "save");
            String copy = out.getString("savedFolder");
            h.assertTrue(c.named("", all ? "Канал (2)" : "Канал (3)").getString("id").equals(copy), "duplicate");
            String child = c.named(copy, "Участок").getString("id");
            h.assertTrue(c.named(child, "Второй") != null && (c.named(child, "Первый") != null) == all
                    && (c.named(copy, "Пусто") != null) == all, "selection");
            h.assertTrue(!library.apply(p, req, out, "saveFolder"), "replay");
        }
        h.succeed();
    }

    // Stored DEFLATE blocks make the size deterministic even with repeated stone.
    private static String large(GameTestHelper h, int padding) throws Exception {
        var bytes = new ByteArrayOutputStream();
        var deflater = new Deflater(Deflater.NO_COMPRESSION);
        try (var out = new DataOutputStream(new DeflaterOutputStream(bytes, deflater))) {
            out.writeShort(-1);
            out.writeUTF("R".repeat(padding));
            out.writeInt(0);
            for (int i = 0; i < 5; i++) {
                String name = "M" + i;
                int width = i == 4 ? 400 : 250, depth = i == 4 ? 2 : 374;
                var model = BG2Data.statePosListToNBTMapArray(new ArrayList<>(List.of(
                        new StatePos(Blocks.STONE.defaultBlockState(), BlockPos.ZERO))));
                model.put("endpos", BG2Data.writeBlockPos(new BlockPos(width - 1, 0, depth - 1)));
                model.putIntArray("statelist", new int[width * depth]);
                var raw = new ShareCode(name, model).raw(h.getLevel());
                out.writeShort(0);
                out.writeUTF(name);
                out.writeInt(raw.length);
                out.write(raw);
            }
        } finally {
            deflater.end();
        }
        int target = (FolderCode.MAX - FolderCode.PREFIX.length()) * 3 / 4;
        if (padding == 1 && bytes.size() != target) return large(h, 1 + target - bytes.size());
        return FolderCode.PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray());
    }

    @GameTest(template = "empty")
    public static void millionCharacters(GameTestHelper h) throws Exception {
        var p = BlueprintTests.survival(h, "MaxFolder");
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("blueprint_gadget:blueprint_gadget")));
        p.setItemInHand(InteractionHand.MAIN_HAND, tool);
        var library = new Library(p, tool, 2);
        String text = large(h, 1);
        h.assertTrue(text.length() == FolderCode.MAX && !FolderCode.accepts(text + "a"), "limit " + text.length());
        var req = new CompoundTag();
        req.putInt("offset", FolderCode.PART);
        req.putString("code", text.substring(0, FolderCode.PART));
        h.assertTrue(!library.appendPart(req), "misordered");
        for (int i = 0; i < text.length(); i += FolderCode.PART) {
            int end = Math.min(text.length(), i + FolderCode.PART);
            req.putInt("offset", i);
            req.putString("code", text.substring(i, end));
            if (end < text.length()) h.assertTrue(library.appendPart(req), "part " + i);
            else h.assertTrue(library.apply(p, req, new CompoundTag(), "pasteFolder"), "last part");
        }
        System.out.println("Folder import verified " + text.length());
        h.succeed();
    }
}
