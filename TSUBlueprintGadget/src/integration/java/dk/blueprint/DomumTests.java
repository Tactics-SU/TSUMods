package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.setup.Registration;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.context.ItemActionContext;
import com.ldtteam.domumornamentum.block.IMateriallyTexturedBlock;
import com.ldtteam.domumornamentum.entity.block.IMateriallyTexturedBlockEntity;
import com.ldtteam.domumornamentum.client.model.data.MaterialTextureData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import java.util.*;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.ldtteam.domumornamentum.block.decorative.PanelBlock;
import com.ldtteam.domumornamentum.block.types.TrapdoorType;
import com.ldtteam.domumornamentum.recipe.architectscutter.ArchitectsCutterRecipe;
import com.ldtteam.domumornamentum.recipe.architectscutter.ArchitectsCutterRecipeInput;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.SimpleContainer;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class DomumTests {
    @GameTest(template = "empty", batch = "berezkaDoors", timeoutTicks = 650)
    public static void berezkaDoors(GameTestHelper h) throws Exception {
        var file = java.nio.file.Path.of("..", "..", "..", "design", "Berezka-07-White",
                "Berezka-07-White-0.18.2-BP1.txt");
        if (!java.nio.file.Files.isRegularFile(file) || !net.neoforged.fml.ModList.get().isLoaded("railways")
                || !net.neoforged.fml.ModList.get().isLoaded("framedblocks")) {
            h.succeed();
            return;
        }
        var level = h.getLevel();
        var p = BlueprintTests.survival(h, "Berezka");
        p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("blueprint_gadget:blueprint_gadget")));
        p.setItemInHand(InteractionHand.MAIN_HAND, tool);
        var cells = AreaMask.working(ShareCode.decode(java.nio.file.Files.readString(file).strip(), level).data());
        var row = new CompoundTag();
        row.putString("id", "berezka");
        new GadgetStorage(tool, BG2Data.get(p.server.overworld())).activate(row, cells);
        var dest = h.absolutePos(new BlockPos(4, 82, 4));
        for (int z = -20; z <= 20; z++) level.getChunkAt(dest.south(z));
        p.setPos(dest.west(4).getCenter());
        GadgetNBT.setAnchorPos(tool, dest.below());
        tool.use(level, p, InteractionHand.MAIN_HAND);
        h.runAfterDelay(550, () -> {
            int doors = 0, signs = 0;
            for (var c : cells) {
                var pos = dest.offset(c.pos);
                if (PairedBlocks.supported(c.state)) {
                    h.assertTrue(level.getBlockState(pos) == c.state, "door " + c.pos + " " + level.getBlockState(pos));
                    doors++;
                }
                if (c.state.getBlock() instanceof net.minecraft.world.level.block.SignBlock) {
                    h.assertTrue(level.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.SignBlockEntity sign
                            && sign.getFrontText().hasGlowingText()
                            && sign.getFrontText().getColor() == net.minecraft.world.item.DyeColor.YELLOW
                            && sign.getFrontText().getMessage(1, false).getString().equals("М1"),
                            "display " + c.pos + " " + level.getBlockState(pos) + " support "
                                    + level.getBlockState(pos.relative(c.state.getValue(net.minecraft.world.level.block.WallSignBlock.FACING).getOpposite())));
                    signs++;
                }
            }
            h.assertTrue(doors == 32 && signs == 2, "missing train parts");
            System.out.println("Berezka world PASSED 16 doors and 2 signs");
            h.succeed();
        });
    }

    private static ItemStack panel(GameTestHelper h, String type, Block material) {
        var level = h.getLevel();
        var recipe = (ArchitectsCutterRecipe) level.getRecipeManager()
                .byKey(ResourceLocation.parse("domum_ornamentum:panel_" + type)).orElseThrow().value();
        var input = new ArchitectsCutterRecipeInput(new SimpleContainer(new ItemStack(material)));
        return recipe.assemble(input, level.registryAccess());
    }

    @GameTest(template = "empty", batch = "panels", timeoutTicks = 180)
    public static void cutterPanels(GameTestHelper h) throws Exception {
        var p = BlueprintTests.survival(h, "Panels");
        var level = h.getLevel();
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("blueprint_gadget:blueprint_gadget")));
        p.setItemInHand(InteractionHand.MAIN_HAND, tool);
        var full = panel(h, "full", Blocks.CYAN_CONCRETE);
        var boss = panel(h, "boss", Blocks.CYAN_CONCRETE);
        var other = panel(h, "full", Blocks.WHITE_CONCRETE);
        var block = (PanelBlock) Block.byItem(full.getItem());
        var parts = Map.of(block.getMainComponent().getId(), (Block) Blocks.CYAN_CONCRETE);
        var cells = new ArrayList<StatePos>();
        var dest = h.absolutePos(new BlockPos(4, 8, 4));
        for (int i = 0; i < 24; i++) {
            var pos = new BlockPos(i % 6, 0, i / 6);
            var state = block.defaultBlockState().setValue(PanelBlock.TYPE, TrapdoorType.FULL)
                    .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING,
                            i < 12 ? Direction.EAST : Direction.WEST);
            cells.add(new DecorCell(new StatePos(state, pos), parts));
            level.setBlockAndUpdate(dest.offset(pos).below(), Blocks.STONE.defaultBlockState());
        }
        var expected = DomumDecor.stack((DecorCell) cells.getFirst());
        h.assertTrue(full.getCount() == 4 && DecorCell.sameFinish(expected, full), "cutter mismatch " + full.getComponents());
        h.assertTrue(!DomumDecor.id(full).equals(DomumDecor.id(boss)), "panel variants merged");
        var mixed = new ArrayList<StatePos>();
        mixed.add(cells.getFirst());
        mixed.add(new DecorCell(new StatePos(cells.getFirst().state.setValue(PanelBlock.TYPE, TrapdoorType.BOSS),
                BlockPos.ZERO.east()), parts));
        var selection = new PreviewSelection(ignored -> {});
        selection.loadCells(mixed, new CompoundTag(), p, false);
        h.assertTrue(selection.materials().size() == 2, "mixed panel estimate");
        var filtered = MaterialFilter.apply(p, BG2Data.statePosListToNBTMapArray(mixed),
                Set.of(DomumDecor.id(full)), new int[0]);
        h.assertTrue(filtered != null && BG2Data.statePosListFromNBTMapArray(filtered).getFirst().state.isAir()
                && BG2Data.statePosListFromNBTMapArray(filtered).getLast().state.getValue(PanelBlock.TYPE)
                == TrapdoorType.BOSS, "panel filter");
        p.getInventory().setItem(1, boss);
        p.getInventory().setItem(2, other);
        p.getInventory().setItem(3, full.copyWithCount(24));
        var counts = new CompoundTag();
        TemplateInventory.count(p, null, counts, expected);
        h.assertTrue(counts.getInt(DomumDecor.id(expected)) == 24, "panel stock " + counts);
        // Исходный BP1 из отчёта доступен только в рабочей папке проекта.
        var fixture = java.nio.file.Path.of("..", "..", "..", "design", "Berezka-07-White", "Berezka-07-White-BP1.txt");
        if (java.nio.file.Files.isRegularFile(fixture) && net.neoforged.fml.ModList.get().isLoaded("railways")
                && net.neoforged.fml.ModList.get().isLoaded("framedblocks")) {
            var model = ShareCode.decode(java.nio.file.Files.readString(fixture).strip(), level).data();
            var world = BG2Data.get(p.server.overworld());
            var inventory = new TemplateInventory(tool, world, new GadgetStorage(tool, world));
            var reply = new CompoundTag();
            reply.put("data", model);
            reply.put("stock", inventory.stock(p, model));
            selection.load(reply, p, false);
            var panels = selection.materials().stream().filter(m -> m.id().equals(DomumDecor.id(full)))
                    .findFirst().orElseThrow();
            h.assertTrue(panels.have() == 24 && panels.need() == 24, "Berezka estimate " + panels);
            System.out.println("Berezka BP1 panels PASSED 24/24");
            var updated = fixture.resolveSibling("Berezka-07-White-0.18.2-BP1.txt");
            if (java.nio.file.Files.isRegularFile(updated)) {
                var complete = ShareCode.decode(java.nio.file.Files.readString(updated).strip(), level).data();
                var train = AreaMask.working(complete);
                selection.loadCells(train, new CompoundTag(), p, false);
                var bill = new HashMap<String, Integer>();
                for (var item : selection.materials()) bill.put(item.id(), item.need());
                h.assertTrue(train.stream().filter(c -> PairedBlocks.supported(c.state)).count() == 32
                        && bill.getOrDefault("create:train_door", 0) == 16
                        && bill.getOrDefault("minecraft:yellow_dye", 0) == 2
                        && bill.getOrDefault("minecraft:glow_ink_sac", 0) == 2
                        && bill.getOrDefault(DomumDecor.id(full), 0) == 24, "updated train " + bill);
                System.out.println("Berezka complete PASSED " + selection.size() + " cells, "
                        + bill.values().stream().mapToInt(Integer::intValue).sum() + " items");
            }
        }
        var row = new CompoundTag();
        row.putString("id", "panels");
        new GadgetStorage(tool, BG2Data.get(p.server.overworld())).activate(row, cells);
        tool.getCapability(Capabilities.EnergyStorage.ITEM).receiveEnergy(2000000, false);
        p.setPos(dest.north(2).getCenter());
        GadgetNBT.setAnchorPos(tool, dest.below());
        tool.use(level, p, InteractionHand.MAIN_HAND);
        h.runAfterDelay(110, () -> {
            for (var cell : cells) {
                var pos = dest.offset(cell.pos);
                h.assertTrue(level.getBlockState(pos).equals(cell.state), "panel state " + level.getBlockState(pos));
                h.assertTrue(level.getBlockEntity(pos) instanceof IMateriallyTexturedBlockEntity t
                        && parts.equals(t.getTextureData().getTexturedComponents()), "panel finish");
            }
            h.assertTrue(p.getInventory().getItem(3).isEmpty() && boss.getCount() == 4 && other.getCount() == 4,
                    "panel payment");
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "domum", timeoutTicks = 220)
    public static void sails(GameTestHelper h) throws Exception {
        var p = BlueprintTests.survival(h, "Domum");
        var level = h.getLevel();
        var copy = new ItemStack(Registration.CopyPaste_Gadget.get());
        var hand = InteractionHand.MAIN_HAND;
        p.setItemInHand(hand, copy);
        var origin = h.absolutePos(new BlockPos(4, 12, 4));
        var names = List.of("vanilla_stairs_compat", "vanilla_stairs_compat", "vanilla_slab_compat", "shingle",
                "shingle_slab", "shingle_flat", "shingle_steep", "panel", "blockpaperwall");
        var textures = new ArrayList<MaterialTextureData>();
        for (int i = 0; i < names.size(); i++) {
            var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("domum_ornamentum:" + names.get(i)));
            var pos = origin.east(i);
            level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(pos, block.defaultBlockState());
            var form = (IMateriallyTexturedBlock) block;
            var parts = new LinkedHashMap<ResourceLocation,Block>();
            for (var entry : form.getComponents()) {
                var material = i == 0 ? Blocks.WHITE_WOOL : i == 1 ? Blocks.CYAN_WOOL : entry.getDefault();
                parts.put(entry.getId(), material);
            }
            var texture = new MaterialTextureData(parts);
            textures.add(texture);
            ((IMateriallyTexturedBlockEntity)level.getBlockEntity(pos)).updateTextureDataWith(texture);
        }
        var end = origin.east(names.size()-1);
        GadgetNBT.setCopyStartPos(copy, origin);
        GadgetNBT.setCopyEndPos(copy, end);
        Registration.CopyPaste_Gadget.get().buildAndStore(new ItemActionContext(end,
                new BlockHitResult(end.getCenter(), Direction.UP, end, false), p, level, hand, copy), copy);
        var data = BG2Data.get(p.server.overworld());
        var captured = data.getCopyPasteList(GadgetNBT.getUUID(copy), false);
        h.assertTrue(captured.stream().allMatch(c -> c instanceof DecorCell), "missing Domum materials");
        var saved = BG2Data.statePosListToNBTMapArray(captured);
        var code = new ShareCode("Sails", saved).encode(level);
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("blueprint_gadget:blueprint_gadget")));
        p.setItemInHand(hand, tool);
        var library = new Library(p, tool, 2);
        var req = new net.minecraft.nbt.CompoundTag();
        req.putString("code", code);
        var reply = new net.minecraft.nbt.CompoundTag();
        h.assertTrue(library.apply(p, req, reply, "paste"), "BP1 import");
        var selection = new PreviewSelection(ignored -> {});
        selection.load(reply, p, false);
        h.assertTrue(selection.materials().size() == names.size(), "separate variants " + selection.materials());
        var filtered = MaterialFilter.apply(p, saved, Set.of(selection.materials().getFirst().id()), new int[0]);
        h.assertTrue(filtered != null && BG2Data.statePosListFromNBTMapArray(filtered).stream()
                .filter(c -> c instanceof DecorCell).count() == names.size() - 1, "filter variants");
        req.putString("id", reply.getString("pending"));
        h.assertTrue(library.apply(p, req, new net.minecraft.nbt.CompoundTag(), "load"), "library load");
        var active = data.getCopyPasteList(GadgetNBT.getUUID(tool), false);
        var transformed = BlueprintTransform.X.apply(BlueprintTransform.RIGHT.apply(active));
        var dest = origin.south(6);
        for (int i = 0; i < names.size(); i++) {
            level.setBlockAndUpdate(dest.east(i).below(), Blocks.STONE.defaultBlockState());
            var d = (DecorCell) active.get(i);
            h.assertTrue(d.parts.equals(textures.get(i).getTexturedComponents()), "changed parts " + i);
            h.assertTrue(transformed.stream().anyMatch(c -> c instanceof DecorCell t && t.parts.equals(d.parts)), "transform");
            if (i != 0) p.getInventory().setItem(i + 1, DomumDecor.stack(d));
        }
        tool.getCapability(Capabilities.EnergyStorage.ITEM).receiveEnergy(2000000, false);
        p.setPos(dest.north(2).getCenter());
        GadgetNBT.setAnchorPos(tool, dest.below());
        tool.use(level, p, hand);
        h.runAfterDelay(85, () -> {
            h.assertTrue(level.isEmptyBlock(dest), "cyan stairs paid for white stairs");
            for (int i = 1; i < names.size(); i++) {
                var pos = dest.east(i);
                var be = level.getBlockEntity(pos);
                h.assertTrue(be instanceof IMateriallyTexturedBlockEntity t && textures.get(i).equals(t.getTextureData()),
                        "wrong material " + names.get(i) + " " + level.getBlockState(pos) + " " + be);
                h.assertTrue(p.getInventory().getItem(i + 1).isEmpty(), "unpaid " + i);
            }
            p.getInventory().setItem(1, DomumDecor.stack((DecorCell)active.getFirst()));
            GadgetNBT.setAnchorPos(tool, dest.below());
            tool.use(level, p, hand);
        });
        h.runAfterDelay(175, () -> {
            h.assertTrue(level.getBlockEntity(dest) instanceof IMateriallyTexturedBlockEntity t
                    && textures.getFirst().equals(t.getTextureData()), "white stairs");
            System.out.println("Domum sails PASSED");
            h.succeed();
        });
    }
}
