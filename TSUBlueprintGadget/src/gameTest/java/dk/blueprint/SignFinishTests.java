package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class SignFinishTests {
    @GameTest(template = "empty", batch = "signFinish", timeoutTicks = 160)
    public static void styledSigns(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var p = BlueprintTests.survival(h, "SignFinish");
        var hand = InteractionHand.MAIN_HAND;
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
        p.setItemInHand(hand, tool);
        var source = h.absolutePos(new BlockPos(4, 44, 4));
        var state = Blocks.OAK_SIGN.defaultBlockState();
        level.setBlockAndUpdate(source.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(source, state);
        var sign = (SignBlockEntity) level.getBlockEntity(source);
        sign.setText(sign.getFrontText().setMessage(0, Component.literal("М1 КОЛЬЦЕВАЯ"))
                .setColor(DyeColor.YELLOW).setHasGlowingText(true), true);
        sign.setText(sign.getBackText().setMessage(2, Component.literal("Back")).setColor(DyeColor.BLUE), false);
        var cells = new ArrayList<StatePos>();
        for (int i = 0; i < 2; i++)
            cells.add(DecorCell.read(new StatePos(state, BlockPos.ZERO.east(i)), sign, p));
        var code = new ShareCode("Signs", BG2Data.statePosListToNBTMapArray(cells)).encode(level);
        var model = ShareCode.decode(code, level).data();
        var world = BG2Data.get(p.server.overworld());
        var storage = new GadgetStorage(tool, world);
        var dest = source.south(5);
        for (int i = 0; i < 2; i++) level.setBlockAndUpdate(dest.east(i).below(), Blocks.STONE.defaultBlockState());
        var inv = p.getInventory();
        inv.add(new ItemStack(Items.OAK_SIGN, 2));
        inv.add(new ItemStack(Items.YELLOW_DYE, 2));
        inv.add(new ItemStack(Items.BLUE_DYE, 2));
        var row = new CompoundTag();
        row.putString("id", "signs");
        storage.activate(row, BlueprintTransform.X.apply(BlueprintTransform.X.apply(AreaMask.working(model))));
        tool.getCapability(Capabilities.EnergyStorage.ITEM).receiveEnergy(2000000, false);
        p.setPos(dest.north(2).getCenter());
        GadgetNBT.setAnchorPos(tool, dest.below());
        tool.use(level, p, hand);
        h.runAfterDelay(30, () -> {
            h.assertTrue(level.isEmptyBlock(dest) && inv.countItem(Items.OAK_SIGN) == 2
                    && inv.countItem(Items.YELLOW_DYE) == 2 && inv.countItem(Items.BLUE_DYE) == 2, "partial sign charge");
            inv.add(new ItemStack(Items.GLOW_INK_SAC, 2));
            var reply = new CompoundTag();
            reply.put("data", model);
            reply.put("stock", new TemplateInventory(tool, world, storage).stock(p, model));
            var selection = new PreviewSelection(ignored -> {});
            selection.load(reply, p, false);
            h.assertTrue(selection.materials().size() == 4 && selection.materials().stream()
                    .allMatch(m -> m.need() == 2 && m.have() == 2), "sign estimate " + selection.materials());
            GadgetNBT.setAnchorPos(tool, dest.below());
            tool.use(level, p, hand);
        });
        h.runAfterDelay(95, () -> {
            for (int i = 0; i < 2; i++) {
                h.assertTrue(level.getBlockEntity(dest.east(i)) instanceof SignBlockEntity placed
                        && placed.getFrontText().getColor() == DyeColor.YELLOW && placed.getFrontText().hasGlowingText()
                        && placed.getFrontText().getMessage(0, false).getString().equals("М1 КОЛЬЦЕВАЯ")
                        && placed.getBackText().getColor() == DyeColor.BLUE && !placed.getBackText().hasGlowingText()
                        && placed.getBackText().getMessage(2, false).getString().equals("Back"), "lost sign finish");
            }
            h.assertTrue(inv.countItem(Items.OAK_SIGN) + inv.countItem(Items.YELLOW_DYE)
                    + inv.countItem(Items.BLUE_DYE) + inv.countItem(Items.GLOW_INK_SAC) == 0, "sign cost");
            inv.add(new ItemStack(Items.OAK_SIGN));
            inv.add(new ItemStack(Items.YELLOW_DYE));
            inv.add(new ItemStack(Items.BLUE_DYE));
            inv.add(new ItemStack(Items.GLOW_INK_SAC));
            GadgetNBT.setAnchorPos(tool, dest.below());
            tool.use(level, p, hand);
            h.runAfterDelay(30, () -> {
                h.assertTrue(inv.countItem(Items.OAK_SIGN) == 1 && inv.countItem(Items.YELLOW_DYE) == 1
                        && inv.countItem(Items.BLUE_DYE) == 1 && inv.countItem(Items.GLOW_INK_SAC) == 1, "repeat sign charge");
                h.succeed();
            });
        });
    }
}
