package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.setup.Registration;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;

import java.util.*;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class ExchangeTests {
    @GameTest(template = "empty", timeoutTicks = 160)
    public static void exchange(GameTestHelper h) throws Exception {
        var p = BlueprintTests.survival(h, "Sender");
        var inv = p.getInventory();
        var tool =
                new ItemStack(
                        BuiltInRegistries.ITEM.get(
                                ResourceLocation.parse("blueprint_gadget:blueprint_gadget")));
        p.setItemInHand(InteractionHand.MAIN_HAND, tool);
        var bg = BG2Data.get(p.server.overworld());
        var src = new ItemStack(Registration.CopyPaste_Gadget.get());
        GadgetNBT.setTemplateName(src, "Source");
        GadgetNBT.setCopyUUID(src);
        var sourceId = GadgetNBT.getUUID(src);
        bg.addToCopyPaste(
                sourceId,
                new ArrayList<>(
                        List.of(new StatePos(Blocks.BRICKS.defaultBlockState(), BlockPos.ZERO))));
        inv.setItem(2, src);
        var cut = new ItemStack(Registration.CutPaste_Gadget.get());
        bg.addToCopyPaste(GadgetNBT.getUUID(cut), bg.getCopyPasteList(sourceId, false));
        inv.setItem(3, cut);
        var lib = new Library(p, tool, 2);
        var req = new CompoundTag();
        req.putString("id", "2");
        h.assertTrue(lib.inventoryTemplates(p).size() == 1, "unexpected cut gadget");
        var unnamed = src.copy();
        GadgetNBT.setTemplateName(unnamed, "");
        inv.setItem(2, unnamed);
        var blank = new Library(p, tool, 2);
        blank.inventoryTemplates(p);
        h.assertTrue(!blank.apply(p, req, new CompoundTag(), "load"), "generated a default name");
        for (String invalid : List.of("", "   ", "\u00a0", "\u200b")) {
            req.putString("name", invalid);
            h.assertTrue(!blank.apply(p, req, new CompoundTag(), "loadAs"), "blank name accepted");
        }
        h.assertTrue(
                !Library.active(tool)
                        && Catalog.get(p.server, GadgetNBT.getUUID(tool)).rows.isEmpty(),
                "blank import changed gadget");
        req.remove("name");
        inv.setItem(2, src);
        var before = src.copy();
        GadgetNBT.setCopyUUID(src);
        h.assertTrue(!lib.apply(p, req, new CompoundTag(), "load"), "stale source");
        inv.setItem(2, before);
        var out = new CompoundTag();
        h.assertTrue(lib.apply(p, req, out, "load"), "copy gadget import");
        var export = new CompoundTag();
        export.putString("id", out.getString("imported"));
        req.putString("name", "Second");
        h.assertTrue(lib.apply(p, req, new CompoundTag(), "loadAs"), "second active");
        var active = tool.copy();
        out = new CompoundTag();
        h.assertTrue(
                !lib.apply(p, export, out, "export") && out.getString("reason").equals("noPaper"),
                "missing paper");
        for (int i = 1; i < inv.items.size(); i++)
            if (inv.getItem(i).isEmpty()) inv.setItem(i, new ItemStack(Items.STONE));
        inv.setItem(4, new ItemStack(Items.PAPER, 2));
        out = new CompoundTag();
        h.assertTrue(
                !lib.apply(p, export, out, "export")
                        && out.getString("reason").equals("noSpace")
                        && inv.getItem(4).getCount() == 2,
                "full inventory");
        inv.setItem(5, ItemStack.EMPTY);
        h.assertTrue(
                lib.apply(p, export, new CompoundTag(), "export") && inv.getItem(4).getCount() == 1,
                "paper consumption");
        var gift = inv.getItem(5);
        h.assertTrue(
                gift.is(Registration.Template.get())
                        && "Source".equals(GadgetNBT.getTemplateName(gift))
                        && ItemStack.matches(tool, active),
                "export changed active");
        h.assertTrue(
                lib.apply(p, export, new CompoundTag(), "export")
                        && inv.getItem(4).is(Registration.Template.get()),
                "single sheet replacement");
        var giftId = GadgetNBT.getUUID(gift);
        h.assertTrue(
                !giftId.equals(GadgetNBT.getUUID(inv.getItem(4))) && !giftId.equals(sourceId),
                "shared template identity");
        var other = BlueprintTests.survival(h, "Receiver");
        var receiver = new ItemStack(tool.getItem());
        other.setItemInHand(InteractionHand.MAIN_HAND, receiver);
        other.getInventory().setItem(1, inv.removeItemNoUpdate(5));
        other.getInventory().setItem(2, inv.removeItemNoUpdate(inv.selected));
        var receive = new Library(other, receiver, 2);
        h.assertTrue(receive.inventoryTemplates(other).size() == 2, "active gadget and gift");
        req.putString("id", "1");
        h.assertTrue(receive.apply(other, req, new CompoundTag(), "load"), "gift transfer");
        req.putString("id", "2");
        h.assertTrue(
                receive.apply(other, req, new CompoundTag(), "load")
                        && "Second".equals(GadgetNBT.getTemplateName(receiver)),
                "active blueprint transfer");
        bg.getCopyPasteList(GadgetNBT.getUUID(receiver), false).getFirst().state =
                Blocks.DIRT.defaultBlockState();
        for (var id : List.of(sourceId, giftId, GadgetNBT.getUUID(tool)))
            h.assertTrue(
                    bg.getCopyPasteList(id, false).getFirst().state.is(Blocks.BRICKS),
                    "aliased imported blocks");
        h.assertTrue(ItemStack.matches(tool, active), "other gadget modified");
        var send = new CompoundTag();
        send.putString(
                "id",
                Catalog.get(other.server, GadgetNBT.getUUID(receiver))
                        .named("", "Source")
                        .getString("id"));
        var result = new CompoundTag();
        h.assertTrue(receive.apply(other, send, result, "share"), "encode selected");
        var code = result.getString("code");
        h.assertTrue(code.startsWith("BP1:") && code.length() <= 256, "chat length");
        var dest = new ItemStack(tool.getItem());
        p.setItemInHand(InteractionHand.MAIN_HAND, dest);
        var paste = new Library(p, dest, 2);
        var input = new CompoundTag();
        for (String invalid :
                List.of("hello", "BP1:AAA", code.substring(0, code.length() - 5), code + "xxx")) {
            input.putString("code", invalid);
            h.assertTrue(!paste.apply(p, input, new CompoundTag(), "paste"), "bad code accepted");
        }
        input.putString("code", code);
        var preview = new CompoundTag();
        h.assertTrue(
                paste.apply(p, input, preview, "paste") && !Library.active(dest),
                "preview changed library");
        input.putString("id", preview.getString("pending"));
        h.assertTrue(
                paste.apply(p, input, new CompoundTag(), "load")
                        && "Source".equals(GadgetNBT.getTemplateName(dest)),
                "import code");
        h.assertTrue(
                bg.getCopyPasteList(GadgetNBT.getUUID(dest), false)
                        .getFirst()
                        .state
                        .is(Blocks.BRICKS),
                "code mismatch");
        var bridge = new ArrayList<StatePos>();
        for (int i = -4; i <= 4; i++)
            for (int j = 0; j < 2; j++)
                bridge.add(
                        new StatePos(Blocks.OAK_PLANKS.defaultBlockState(), new BlockPos(j, 0, i)));
        var bridgeData = BG2Data.statePosListToNBTMapArray(bridge);
        String bridgeCode = new ShareCode("Мост", bridgeData).encode(p.level());
        h.assertTrue(
                ShareCode.decode(bridgeCode, p.level()).data().equals(bridgeData),
                "bridge origin or palette changed");
        System.out.println(
                "Blueprint chat PASSED single=" + code.length() + " bridge=" + bridgeCode.length());
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 300)
    public static void largeCode(GameTestHelper h) throws Exception {
        var palette =
                List.of(
                        Blocks.WHITE_CONCRETE,
                        Blocks.ORANGE_CONCRETE,
                        Blocks.MAGENTA_CONCRETE,
                        Blocks.LIGHT_BLUE_CONCRETE,
                        Blocks.YELLOW_CONCRETE,
                        Blocks.LIME_CONCRETE,
                        Blocks.PINK_CONCRETE,
                        Blocks.GRAY_CONCRETE,
                        Blocks.LIGHT_GRAY_CONCRETE,
                        Blocks.CYAN_CONCRETE,
                        Blocks.PURPLE_CONCRETE,
                        Blocks.BLUE_CONCRETE,
                        Blocks.BROWN_CONCRETE,
                        Blocks.GREEN_CONCRETE,
                        Blocks.RED_CONCRETE,
                        Blocks.BLACK_CONCRETE);
        var random = new Random(42);
        for (String pattern : List.of("plain", "road", "mosaic")) {
            var list = new ArrayList<StatePos>();
            for (int z = 0; z < 100; z++)
                for (int x = 0; x < 100; x++) {
                    var block =
                            switch (pattern) {
                                case "road" ->
                                        x % 10 == 5 && z % 8 < 4
                                                ? Blocks.WHITE_CONCRETE
                                                : Blocks.STONE;
                                case "mosaic" -> palette.get(random.nextInt(palette.size()));
                                default -> Blocks.STONE;
                            };
                    list.add(new StatePos(block.defaultBlockState(), new BlockPos(x, 0, z)));
                }
            var data = BG2Data.statePosListToNBTMapArray(list);
            var code = new ShareCode("100x100", data).exportCode(h.getLevel());
            var restored = ShareCode.decode(code, h.getLevel());
            var copy = BG2Data.statePosListFromNBTMapArray(restored.data());
            h.assertTrue(
                    list.size() == copy.size() && data.equals(restored.data()),
                    "large code mismatch");
            for (int i = 0; i < list.size(); i++) {
                var a = list.get(i);
                var b = copy.get(i);
                if (a.state != b.state || !a.pos.equals(b.pos))
                    throw new AssertionError("model changed at " + i);
            }
            System.out.println(
                    "Blueprint 10000 "
                            + pattern
                            + " chars="
                            + code.length()
                            + " nbt="
                            + data.sizeInBytes());
        }
        var station = new ArrayList<StatePos>();
        int index = 0;
        for (var pos : BlockPos.betweenClosed(0, 0, 0, 78, 6, 161)) {
            var block = index++ < 49_232 ? palette.get(random.nextInt(palette.size())) : Blocks.AIR;
            station.add(new StatePos(block.defaultBlockState(), pos.immutable()));
        }
        var model = BG2Data.statePosListToNBTMapArray(station);
        var player = BlueprintTests.survival(h, "Station");
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
        player.setItemInHand(InteractionHand.MAIN_HAND, tool);
        var catalog = Catalog.get(player.server, GadgetNBT.getUUID(tool));
        var row = catalog.create("", "Вокзал", false);
        catalog.store(row, model);
        catalog.rows.put(row.getString("id"), row);
        var library = new Library(player, tool, 2);
        var request = new CompoundTag();
        request.putString("id", row.getString("id"));
        var response = new CompoundTag();
        h.assertTrue(library.apply(player, request, response, "share"), "station export rejected");
        var text = new String(response.getByteArray("folderCode"), java.nio.charset.StandardCharsets.US_ASCII);
        h.assertTrue(text.startsWith(FolderCode.PREFIX) && text.length() > ShareCode.MAX, "expected folder");
        var folder = FolderCode.decode(text, h.getLevel(), new CompoundTag());
        h.assertTrue(model.equals(folder.preview(1)), "station changed during export");
        var unsupported = new ArrayList<StatePos>();
        unsupported.add(new StatePos(Blocks.LAVA.defaultBlockState(), BlockPos.ZERO));
        catalog.store(row, BG2Data.statePosListToNBTMapArray(unsupported));
        var rejected = new CompoundTag();
        h.assertTrue(!library.apply(player, request, rejected, "share")
                && "minecraft:lava".equals(rejected.getString("failedBlock"))
                && !rejected.contains("folderCode") && !rejected.contains("code"), "invalid block shared");
        System.out.println("Blueprint station PASSED chars=" + text.length());
        h.succeed();
    }
}
