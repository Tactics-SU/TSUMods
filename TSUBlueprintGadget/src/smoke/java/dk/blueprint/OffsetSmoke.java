package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.setup.Registration;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.direwolf20.buildinggadgets2.util.modes.Paste;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;

final class OffsetSmoke {
    private static BlockPos anchor;
    private static int wait;
    private static final BlockPos SHIFT = new BlockPos(17, 1, 0);

    private static OffsetScreen pencil(Minecraft mc) {
        BoundsSmoke.clickPencil(mc);
        if (!(mc.screen instanceof OffsetScreen s)) throw new AssertionError("Pencil opened " + mc.screen);
        return s;
    }

    private static void click(OffsetScreen s, int x, int y) {
        if (!s.mouseClicked(s.width / 2 + x, s.height - 122 + y, 0))
            throw new AssertionError("Missing offset control " + x + " " + y);
    }

    static void run(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        mc.player.getInventory().selected = 0;
        var held = mc.player.getMainHandItem();
        int stage = ClientSmoke.stage++;
        boolean standard = stage > 9;
        switch ((stage - 1) % 9) {
            case 0 -> {
                mc.player.setYRot(0);
                mc.player.setXRot(standard ? 16 : 10);
                anchor = mc.player.blockPosition().offset(-2, -1, 7);
                server.execute(() -> {
                    var p = server.getPlayerList().getPlayer(id);
                    var tool = new ItemStack(standard ? Registration.CopyPaste_Gadget.get()
                            : BuiltInRegistries.ITEM.get(ResourceLocation.parse("blueprint_gadget:blueprint_gadget")));
                    GadgetNBT.setMode(tool, new Paste());
                    GadgetNBT.getUUID(tool);
                    var cells = new ArrayList<StatePos>();
                    for (var pos : BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(2, 1, 0)))
                        cells.add(new StatePos((pos.getX() == 0 ? Blocks.GOLD_BLOCK : Blocks.CYAN_WOOL)
                                .defaultBlockState(), pos.immutable()));
                    var row = new CompoundTag();
                    row.putString("id", java.util.UUID.randomUUID().toString());
                    row.putString("name", "Offset");
                    new GadgetStorage(tool, BG2Data.get(server.overworld())).activate(row, cells);
                    if (!standard) GadgetNBT.setAnchorPos(tool, anchor);
                    p.getInventory().selected = 0;
                    p.setItemInHand(InteractionHand.MAIN_HAND, tool);
                    p.containerMenu.broadcastChanges();
                });
            }
            case 1 -> {
                if (standard) anchor = com.direwolf20.buildinggadgets2.util.VectorHelper
                        .getLookingAt(mc.player, held).getBlockPos();
                var s = pencil(mc);
                click(s, -65, 27);
                click(s, 65, 67);
                if (!s.draft.equals(new BlockPos(1, -1, 0))) throw new AssertionError("left/down");
                s.mouseClicked(10, 10, 1);
                s.mouseDragged(370, 10, 1, 360, 0);
                s.mouseReleased(370, 10, 1);
            }
            case 2 -> {
                var s = (OffsetScreen)mc.screen;
                if (s.face(1) != Direction.EAST) throw new AssertionError("Turn");
                if (!OffsetScreen.anchor(GadgetNBT.getAnchorPos(held)).equals(anchor))
                    throw new AssertionError("Camera moved target");
                click(s, 65, 27);
                if (s.draft.getX() != 2) throw new AssertionError("Relative right");
                for (int i = 2; i < 64; i++) {
                    click(s, 65, 27);
                    if (s.draft.getX() != i + 1) throw new AssertionError("Expected one block");
                }
                if (s.draft.getX() != 64) throw new AssertionError("Limit");
                click(s, -33, 5);
                click(s, -65, 67);
                s.onClose();
                if (!standard) mc.player.setYRot(0);
                if (mc.player.getYRot() != 0) throw new AssertionError("Camera restore");
            }
            case 3 -> {
                if (!GadgetNBT.getRelativePaste(held).equals(BlockPos.ZERO) || AxisLocks.read(held).mask() != 0)
                    throw new AssertionError("Cancel");
                var s = pencil(mc);
                click(s, -65, 27);
                click(s, -65, 67);
                click(s, -65, 47);
                if (!OffsetScreen.origin(held, anchor.above()).equals(anchor.offset(1, 2, 1)))
                    throw new AssertionError("Ghost position");
                click(s, -33, 5);
                if (!OffsetScreen.origin(held, anchor.above()).equals(anchor.offset(1, 2, 1)))
                    throw new AssertionError("Jump on lock");
                click(s, 65, 67);
                if (!OffsetScreen.origin(held, anchor.above()).equals(anchor.offset(1, 1, 1)))
                    throw new AssertionError("Locked down");
            }
            case 4 -> {
                Screenshot.grab(mc.gameDirectory, standard ? "offset-copy.png" : "offset-tsu.png",
                        mc.getMainRenderTarget(), System.out::println);
                var s = (OffsetScreen)mc.screen;
                click(s, -33, 5);
                click(s, 0, 103);
                if (!s.draft.equals(BlockPos.ZERO)) throw new AssertionError("Reset");
                click(s, -65, 27);
                click(s, -65, 67);
                for (int i = 1; i < 17; i++) click(s, -65, 27);
                if (!s.draft.equals(SHIFT)) throw new AssertionError("17 single clicks");
                click(s, -33, 5);
                click(s, -65, 67);
                click(s, 100, 103);
            }
            case 5 -> {
                wait = 0;
                if (!GadgetNBT.getRelativePaste(held).equals(SHIFT) || AxisLocks.read(held).mask() != 2
                        || AxisLocks.read(held).point().getY() != anchor.getY() + 3)
                    throw new AssertionError("Server offset + lock");
                server.execute(() -> {
                    var p = server.getPlayerList().getPlayer(id);
                    p.getInventory().selected = 0;
                    p.getMainHandItem().use(p.level(), p, InteractionHand.MAIN_HAND);
                });
            }
            case 6 -> {
                var placed = mc.level.getBlockState(anchor.above(2).offset(SHIFT));
                if (!placed.is(Blocks.GOLD_BLOCK) && wait++ < 5) {
                    ClientSmoke.stage--;
                    return;
                }
                if (!placed.is(Blocks.GOLD_BLOCK)) throw new AssertionError("Actual placement " + placed);
            }
            case 7 -> {
                var s = pencil(mc);
                if (!s.draft.equals(SHIFT)) throw new AssertionError("Offset restored");
                click(s, -65, 67);
                var box = s.children().stream().filter(w -> w instanceof net.minecraft.client.gui.components.EditBox)
                        .map(w -> (net.minecraft.client.gui.components.EditBox)w).findFirst().orElseThrow();
                box.setValue("30000000");
                if (s.mouseClicked(s.width / 2 + 100, s.height - 19, 0)) throw new AssertionError("Invalid input accepted");
                box.setValue("-12");
                if (OffsetScreen.origin(held, anchor.above().offset(SHIFT)).getX() != -12)
                    throw new AssertionError("Manual lock");
                click(s, -132, 5);
                click(s, 0, 103);
                if (!s.draft.equals(BlockPos.ZERO.above())) throw new AssertionError("Reset changed locked axis");
                click(s, 100, 103);
            }
            case 8 -> {
                if (!GadgetNBT.getRelativePaste(held).equals(BlockPos.ZERO.above())
                        || AxisLocks.read(held).mask() != 2 || AxisLocks.read(held).point().getY() != anchor.getY() + 4)
                    throw new AssertionError("Reset sync");
                System.out.println("Blueprint offset PASSED " + held.getItem());
                if (standard) ClientSmoke.stage = 24;
            }
        }
    }
}
