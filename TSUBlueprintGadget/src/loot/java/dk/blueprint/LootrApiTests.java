package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.setup.Registration;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.context.ItemActionContext;
import com.direwolf20.buildinggadgets2.util.modes.Paste;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.*;
import noobanidus.mods.lootr.common.api.LootrAPI;
import noobanidus.mods.lootr.common.api.PotDecorationsAdapter;
import noobanidus.mods.lootr.common.api.registry.LootrRegistry;
import noobanidus.mods.lootr.common.block.entity.LootrDecoratedPotBlockEntity;
import noobanidus.mods.lootr.common.entity.LootrChestMinecartEntity;

import java.util.List;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class LootrApiTests {
    private static BlockPos at(BlockPos origin, int i) {
        return origin.offset((i % 3) * 2, 0, (i / 3) * 2);
    }

    @GameTest(template = "empty", batch = "lootrApi", timeoutTicks = 400)
    public static void providers(GameTestHelper h) {
        var level = h.getLevel();
        var player = BlueprintTests.survival(h, "Archaeologist");
        var visitor = BlueprintTests.survival(h, "Visitor");
        player.setGameMode(GameType.CREATIVE);
        var origin = h.absolutePos(new BlockPos(1, 25, 1));
        var target = origin.above(8);
        var end = origin.offset(4, 1, 4);
        var blocks = List.of(LootrRegistry.getChestBlock(), LootrRegistry.getTrappedChestBlock(),
                LootrRegistry.getBarrelBlock(), LootrRegistry.getShulkerBlock(),
                LootrRegistry.getDecoratedPotBlock(), LootrRegistry.getSuspiciousSandBlock(),
                LootrRegistry.getSuspiciousGravelBlock(), LootrRegistry.getInventoryBlock());
        var table = BuiltInLootTables.SIMPLE_DUNGEON;
        player.setPos(origin.getCenter().add(0, 0, -2));
        for (int i = 0; i <= 8; i++) {
            var pos = at(origin, i);
            for (int y : new int[]{0, 8, 16, 24})
                level.setBlockAndUpdate(pos.above(y).below(), Blocks.STONE.defaultBlockState());
            if (i == 8) break;
            level.setBlockAndUpdate(pos, blocks.get(i).defaultBlockState());
            var entity = level.getBlockEntity(pos);
            var info = LootrAPI.resolveBlockEntity(entity);
            h.assertTrue(info != null, "unresolved " + blocks.get(i));
            if (entity instanceof LootrDecoratedPotBlockEntity) {
                var tag = new CompoundTag();
                var sherd = new ItemStack(Items.ARCHER_POTTERY_SHERD);
                new PotDecorationsAdapter(sherd, sherd, sherd, sherd).save(tag);
                entity.loadWithComponents(tag, level.registryAccess());
            }
            if (i == 7) {
                var contents = NonNullList.withSize(info.getInfoContainerSize(), ItemStack.EMPTY);
                contents.set(4, new ItemStack(Items.EMERALD, 9));
                info.setInfoReferenceInventory(contents);
                var opened = LootrAPI.getInventory(info, player);
                h.assertTrue(opened != null && opened.getItem(4).getCount() == 9, "original items");
                opened.removeItem(4, 9);
            } else info.setLootTableInternal(table, 8000 + i);
        }

        level.setBlockAndUpdate(at(origin, 8), Blocks.RAIL.defaultBlockState());
        var point = at(origin, 8).getCenter();
        var cart = new LootrChestMinecartEntity(level, point.x, point.y - .4, point.z);
        cart.setLootTable(table);
        cart.setLootTableSeed(77L);
        level.addFreshEntity(cart);
        var copy = new ItemStack(Registration.CopyPaste_Gadget.get());
        var hand = InteractionHand.MAIN_HAND;
        player.setItemInHand(hand, copy);
        GadgetNBT.setCopyStartPos(copy, origin);
        GadgetNBT.setCopyEndPos(copy, end);
        var hit = new BlockHitResult(end.getCenter(), Direction.UP, end, false);
        var ctx = new ItemActionContext(end, hit, player, level, hand, copy);
        Registration.CopyPaste_Gadget.get().buildAndStore(ctx, copy);
        var bg = BG2Data.get(player.server.overworld());
        var id = GadgetNBT.getUUID(copy);
        var data = BG2Data.statePosListToNBTMapArray(bg.getCopyPasteList(id, false));
        h.assertTrue(data.getList(LootCell.KEY, 10).size() == 9, "capture " + data);
        bg.addToCopyPaste(id, BG2Data.statePosListFromNBTMapArray(data));
        GadgetNBT.setMode(copy, new Paste());
        copy.getCapability(Capabilities.EnergyStorage.ITEM).receiveEnergy(100000, false);
        player.setPos(target.getCenter().add(0, 0, -2));
        GadgetNBT.setAnchorPos(copy, target.below());
        copy.use(level, player, hand);
        h.runAfterDelay(100, () -> {
            for (int i = 0; i < blocks.size(); i++) {
                var pos = at(target, i);
                var old = LootrAPI.resolveBlockEntity(level.getBlockEntity(at(origin, i)));
                var entity = level.getBlockEntity(pos);
                var info = LootrAPI.resolveBlockEntity(entity);
                h.assertTrue(level.getBlockState(pos).is(blocks.get(i)) && info != null,
                        "missing " + blocks.get(i) + " got " + level.getBlockState(pos));
                h.assertTrue(!info.getInfoUUID().equals(old.getInfoUUID()), "shared identity " + blocks.get(i));
                // Проверяем сериализацию самого объекта после установки в мире.
                var saved = entity.saveWithoutMetadata(player.registryAccess());
                var reloaded = entity.getType().create(pos, level.getBlockState(pos));
                reloaded.loadWithComponents(saved, player.registryAccess());
                var persisted = LootrAPI.resolveBlockEntity(reloaded);
                h.assertTrue(persisted != null && persisted.getInfoUUID().equals(info.getInfoUUID()),
                        "identity after reload " + blocks.get(i));
                if (i == 7) {
                    var fresh = LootrAPI.getInventory(info, player);
                    h.assertTrue(fresh.getItem(4).getCount() == 9
                            && LootrAPI.getInventory(old, player).getItem(4).isEmpty(), "shared loot");
                    h.assertTrue(persisted.isInfoReferenceInventory()
                            && persisted.getInfoReferenceInventory().get(4).getCount() == 9, "fixed loot reload");
                    fresh.removeItem(4, 9);
                    var other = LootrAPI.getInventory(info, visitor);
                    h.assertTrue(other.getItem(4).getCount() == 9 && fresh.getItem(4).isEmpty(),
                            "two players share one inventory");
                } else {
                    h.assertTrue(info.getInfoLootTable() == table && info.getInfoLootSeed() != 8000 + i
                            && info.getInfoLootSeed() != 0 && info.getInfoLootSeed() != -1,
                            "lost table or seed " + blocks.get(i));
                    h.assertTrue(persisted.getInfoLootTable() == table && persisted.getInfoLootSeed() == info.getInfoLootSeed(),
                            "lost table after reload " + blocks.get(i));
                }
                if (i == 2) {
                    var first = LootrAPI.getInventory(info, player);
                    var second = LootrAPI.getInventory(info, visitor);
                    h.assertTrue(first != null && second != null && first != second
                            && !first.isEmpty() && !second.isEmpty(), "barrel generation");
                    first.clearContent();
                    h.assertTrue(!second.isEmpty(), "barrel is not personal");
                }
                if (reloaded instanceof LootrDecoratedPotBlockEntity pot)
                    h.assertTrue(pot.getDecorations().front().is(Items.ARCHER_POTTERY_SHERD), "lost sherd");
                System.out.println("Lootr provider OK " + blocks.get(i));
            }
            var carts = level.getEntitiesOfClass(LootrChestMinecartEntity.class, new AABB(at(target, 8)).inflate(1));
            h.assertTrue(carts.size() == 1 && carts.getFirst().getInfoLootTable() == table
                    && carts.getFirst().getInfoLootSeed() != 77L
                    && !carts.getFirst().getUUID().equals(cart.getUUID()), "minecart " + carts);
            var repeat = target.above(16);
            player.setPos(repeat.getCenter().add(0, 0, -2));
            GadgetNBT.setAnchorPos(copy, repeat.below());
            copy.use(level, player, hand);
        });
        h.runAfterDelay(190, () -> {
            for (int i = 0; i < 7; i++) {
                var first = LootrAPI.resolveBlockEntity(level.getBlockEntity(at(target, i)));
                var second = LootrAPI.resolveBlockEntity(level.getBlockEntity(at(target.above(16), i)));
                h.assertTrue(second != null && second.getInfoLootTable() == table
                        && second.getInfoLootSeed() != first.getInfoLootSeed()
                        && !second.getInfoUUID().equals(first.getInfoUUID()), "repeat " + blocks.get(i));
            }
            System.out.println("Lootr repeated paste: same tables, new identities and seeds");
            player.setGameMode(GameType.SURVIVAL);
            player.getInventory().add(new ItemStack(Items.RAIL, 2));
            for (var block : blocks) player.getInventory().add(new ItemStack(block));
            player.setPos(target.above(8).getCenter().add(0, 0, -2));
            GadgetNBT.setAnchorPos(copy, target.above(8).below());
            copy.use(level, player, hand);
        });
        h.runAfterDelay(300, () -> {
            var survival = target.above(8);
            for (int i = 0; i < blocks.size(); i++)
                h.assertTrue(level.isEmptyBlock(at(survival, i)), "survival built " + blocks.get(i));
            h.assertTrue(level.getBlockState(at(survival, 8)).is(Blocks.RAIL), "rail control");
            h.assertTrue(level.getEntitiesOfClass(LootrChestMinecartEntity.class,
                    new AABB(at(survival, 8)).inflate(1)).isEmpty(), "survival cart");
            Registration.CopyPaste_Gadget.get().buildAndStore(ctx, copy);
            var captured = bg.getCopyPasteList(id, false);
            h.assertTrue(captured.stream().noneMatch(s -> s instanceof LootCell l && l.loot != null),
                    "survival captured loot");
            h.succeed();
        });
    }
}
