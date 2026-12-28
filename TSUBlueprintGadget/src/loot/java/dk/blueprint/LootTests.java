package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.setup.Registration;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.context.ItemActionContext;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.decoration.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.*;
import noobanidus.mods.lootr.common.entity.LootrItemFrame;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class LootTests {
    @GameTest(template = "empty", batch = "tower", timeoutTicks = 400)
    public static void tower(GameTestHelper h) throws Exception {
        var p = BlueprintTests.survival(h, "Tower");
        var level = h.getLevel();
        // Общий шаблон GameTest меньше построек. Выше тестовых домов и путей
        // оставляем отдельное место для оригинала, креатива и выживания.
        var origin = h.absolutePos(new BlockPos(1, 96, 1));
        var end = origin.offset(8, 0, 1);
        var hand = InteractionHand.MAIN_HAND;
        p.setGameMode(GameType.CREATIVE);
        p.setPos(origin.getCenter().add(0, 1, -2));
        for (int i : new int[]{0, 2, 4}) level.setBlockAndUpdate(origin.east(i), Blocks.STONE.defaultBlockState());
        var prize = new ItemStack(Items.DIAMOND_SWORD);
        prize.set(DataComponents.CUSTOM_NAME, Component.literal("Tower sword"));
        var display = new GlowItemFrame(level, origin.south(), Direction.SOUTH);
        display.setItem(prize, false);
        display.setRotation(5);
        level.addFreshEntity(display);
        var special = new LootrItemFrame(level, origin.south().east(2), Direction.SOUTH);
        special.lootrSetItem(new ItemStack(Items.EMERALD));
        level.addFreshEntity(special);
        level.addFreshEntity(new ItemFrame(level, origin.south().east(4), Direction.SOUTH));
        level.setBlockAndUpdate(origin.east(6), Blocks.CHEST.defaultBlockState());
        var chest = (ChestBlockEntity) level.getBlockEntity(origin.east(6));
        chest.setItem(7, prize.copy());
        var lootr = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("lootr:lootr_chest"));
        level.setBlockAndUpdate(end.north(), lootr.defaultBlockState());
        var random = (ChestBlockEntity) level.getBlockEntity(end.north());
        random.setLootTable(BuiltInLootTables.SIMPLE_DUNGEON, 12345L);
        var copy = new ItemStack(Registration.CopyPaste_Gadget.get());
        p.setItemInHand(hand, copy);
        GadgetNBT.setCopyStartPos(copy, origin);
        GadgetNBT.setCopyEndPos(copy, end);
        var hit = new BlockHitResult(end.getCenter(), Direction.UP, end, false);
        var ctx = new ItemActionContext(end, hit, p, level, hand, copy);
        Registration.CopyPaste_Gadget.get().buildAndStore(ctx, copy);
        var bg = BG2Data.get(p.server.overworld());
        var tag = BG2Data.statePosListToNBTMapArray(bg.getCopyPasteList(GadgetNBT.getUUID(copy), false));
        h.assertTrue(tag.getList(LootCell.KEY, 10).size() == 5, "capture " + tag);
        h.assertTrue(!tag.toString().contains("Tower sword"), "loot leaked");
        var preview = new CompoundTag();
        preview.put("data", tag);
        var selection = new PreviewSelection(message -> {});
        selection.load(preview, p, false);
        h.assertTrue(selection.materials().stream().filter(m -> m.id().endsWith("item_frame"))
                .mapToInt(selection::need).sum() == 3, "missing frames in bill");
        var plain = selection.materials().stream().filter(m -> m.id().equals(LootFrames.PLAIN)).findFirst().orElseThrow();
        var glow = selection.materials().stream().filter(m -> m.id().equals(LootFrames.GLOW)).findFirst().orElseThrow();
        h.assertTrue(selection.editable(plain) && selection.editable(glow), "frame toggles");
        selection.toggle(plain);
        var options = new CompoundTag();
        selection.writeFilter(options);
        var filter = FilterRequest.read(options);
        h.assertTrue(!filter.empty() && !filter.filtersBlocks(), "frame-only filter must preserve air mode");
        var filtered = filter.apply(p, tag);
        options.put("data", tag);
        selection.load(options, p, true);
        h.assertTrue(selection.need(plain) == 0 && selection.need(glow) == 1, "restore frame filter");
        selection.toggle(plain);
        h.assertTrue(selection.need(plain) == 2 && !selection.filtered(), "enable frames again");
        selection.toggle(glow);
        h.assertTrue(selection.need(plain) == 2 && selection.need(glow) == 0, "disable glow only");
        var supports = BG2Data.statePosListFromNBTMapArray(filtered);
        var test = origin.above(26);
        for (int i : new int[]{0, 2, 4}) {
            var support = test.east(i);
            h.assertTrue(supports.get(i).state.is(Blocks.STONE), "frame filter removed wall");
            level.setBlockAndUpdate(support, supports.get(i).state);
            h.assertTrue(LootPlacement.apply(p, support, (LootCell) supports.get(i)), "filtered paste");
        }
        var placedFrames = level.getEntitiesOfClass(ItemFrame.class, new AABB(test).inflate(5));
        h.assertTrue(placedFrames.size() == 1 && placedFrames.getFirst() instanceof GlowItemFrame,
                "filtered ordinary and Lootr frames " + placedFrames);
        var shifted = BG2Data.statePosListFromNBTMapArray(PasteOrigin.move(tag, 1));
        var rotated = com.direwolf20.buildinggadgets2.util.datatypes.StatePos.rotate90Degrees(shifted, null);
        h.assertTrue(rotated.stream().filter(s -> s instanceof LootCell l && l.turns == 1
                && l.loot != null).count() == 5, "turned loot");
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("blueprint_gadget:blueprint_gadget")));
        p.setItemInHand(hand, tool);
        p.getInventory().setItem(12, copy);
        var library = new Library(p, tool, 2);
        library.inventoryTemplates(p);
        var request = new CompoundTag();
        request.putString("id", "12");
        request.putString("name", "Tower");
        h.assertTrue(library.apply(p, request, new CompoundTag(), "loadAs"), "tower import");
        var target = origin.above(8);
        var anchor = target.below();
        p.setPos(target.getCenter().add(0, 1, -2));
        tool.getCapability(Capabilities.EnergyStorage.ITEM).receiveEnergy(100000, false);
        GadgetNBT.setAnchorPos(tool, anchor);
        tool.use(level, p, hand);
        h.runAfterDelay(95, () -> {
            var frames = level.getEntitiesOfClass(ItemFrame.class, new AABB(target).inflate(6));
            System.out.println("Tower paste " + frames + " chest=" + level.getBlockState(target.east(6))
                    + " lootr=" + level.getBlockState(target.east(8)));
            h.assertTrue(frames.size() == 3, "missing frames " + frames);
            h.assertTrue(frames.stream().anyMatch(f -> f instanceof GlowItemFrame && f.getRotation() == 5
                    && f.getDirection() == Direction.SOUTH && ItemStack.matches(f.getItem(), prize)), "glow");
            h.assertTrue(frames.stream().anyMatch(f -> f instanceof LootrItemFrame
                    && LootrBridge.display(f).is(Items.EMERALD) && !f.getUUID().equals(special.getUUID())), "lootr frame");
            h.assertTrue(level.getBlockEntity(target.east(6)) instanceof ChestBlockEntity placed
                    && ItemStack.matches(placed.getItem(7), prize), "chest prize");
            h.assertTrue(level.getBlockEntity(target.east(8)) instanceof ChestBlockEntity generated
                    && generated.getLootTable() == BuiltInLootTables.SIMPLE_DUNGEON
                    && generated.getLootTableSeed() != 12345L, "loot table");
            p.setGameMode(GameType.SURVIVAL);
            selection.load(preview, p, false);
            h.assertTrue(selection.materials().stream().filter(m -> m.id().endsWith("item_frame"))
                    .mapToInt(selection::need).sum() == 1, "creative frames in survival bill");
            p.getInventory().add(new ItemStack(Items.STONE, 3));
            p.getInventory().add(new ItemStack(Items.CHEST, 2));
            p.getInventory().add(new ItemStack(Items.ITEM_FRAME, 2));
            p.getInventory().add(new ItemStack(Items.GLOW_ITEM_FRAME));
            p.getInventory().add(prize.copy());
            p.setPos(target.above(8).getCenter().add(0, 1, -2));
            var destination = target.above(8);
            h.assertTrue(level.isEmptyBlock(destination.east(6)) && level.isEmptyBlock(destination.east(8)),
                    "tower test area occupied before paste: " + level.getBlockState(destination.east(6))
                            + ", " + level.getBlockState(destination.east(8)));
            GadgetNBT.setAnchorPos(tool, anchor.above(8));
            tool.use(level, p, hand);
        });
        h.runAfterDelay(200, () -> {
            var survival = target.above(8);
            var frames = level.getEntitiesOfClass(ItemFrame.class, new AABB(survival).inflate(6));
            h.assertTrue(frames.size() == 1 && frames.getFirst().getItem().isEmpty(), "survival frames " + frames);
            h.assertTrue(level.isEmptyBlock(survival.east(6)) && level.isEmptyBlock(survival.east(8)),
                    "survival chests: " + level.getBlockState(survival.east(6)) + ", "
                            + level.getBlockState(survival.east(8)) + ", remaining chests="
                            + p.getInventory().countItem(Items.CHEST));
            h.assertTrue(p.getInventory().countItem(Items.ITEM_FRAME) == 1
                    && p.getInventory().countItem(Items.CHEST) == 2
                    && p.getInventory().countItem(Items.DIAMOND_SWORD) == 1, "wrong payment");
            p.setItemInHand(hand, copy);
            Registration.CopyPaste_Gadget.get().buildAndStore(ctx, copy);
            var captured = bg.getCopyPasteList(GadgetNBT.getUUID(copy), false);
            h.assertTrue(captured.get(6).state.isAir() && captured.get(8).state.isAir(),
                    "survival captured chests");
            h.assertTrue(captured.stream().filter(it -> it instanceof LootCell l && l.loot != null).count() == 1,
                    "survival captured loot");
            h.succeed();
        });
    }
}
