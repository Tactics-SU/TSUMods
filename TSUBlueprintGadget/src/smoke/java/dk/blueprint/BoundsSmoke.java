package dk.blueprint;

import com.direwolf20.buildinggadgets2.setup.Registration;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.modes.Copy;
import net.minecraft.client.InputType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

final class BoundsSmoke {
    private static BlockPos a, b;
    static void clickPencil(Minecraft mc) {
        ConstructionSmoke.openMenu(mc, mc.player.getMainHandItem());
        clickOpenPencil(mc);
    }

    static void clickOpenPencil(Minecraft mc) {
        if (mc.screen.children().stream().anyMatch(w -> w instanceof Button b
                && b.getMessage().getString().equals(UiFrame.tr("axes")))) throw new AssertionError("Old XYZ button");
        if (mc.screen instanceof GadgetScreen menu) {
            menu.mouseClicked(menu.width / 2, menu.height / 2 - 54, 0);
            return;
        }
        var key = Component.translatable("buildinggadgets2.radialmenu.copypastemenu");
        var pencil = mc.screen.children().stream().filter(w -> w instanceof Button)
                .map(w -> (Button)w).filter(w -> w.getMessage().getString().equals(key.getString()))
                .findFirst().orElseThrow();
        mc.screen.mouseClicked(pencil.getX() + 10, pencil.getY() + 10, 0);
    }

    private static void pencil(Minecraft mc) {
        clickPencil(mc);
        if (!(mc.screen instanceof BoundsScreen)) throw new AssertionError("Pencil opened " + mc.screen);
    }

    static void run(Minecraft mc) {
        if (ClientSmoke.stage >= 12) { verify(mc); return; }
        int stage = ClientSmoke.stage++;
        boolean standard = stage > 5;
        var held = mc.player.getMainHandItem();
        switch ((stage - 1) % 5) {
            case 0 -> {
                var server = mc.getSingleplayerServer();
                var id = mc.player.getUUID();
                mc.player.setYRot(0);
                mc.player.setXRot(9);
                a = mc.player.blockPosition().offset(-3, 0, 7);
                b = a.offset(6, 3, 4);
                server.execute(() -> {
                    var p = server.getPlayerList().getPlayer(id);
                    var tool = new ItemStack(standard ? Registration.CopyPaste_Gadget.get()
                            : BuiltInRegistries.ITEM.get(ResourceLocation.parse("blueprint_gadget:blueprint_gadget")));
                    GadgetNBT.setMode(tool, new Copy());
                    GadgetNBT.getUUID(tool);
                    GadgetNBT.setCopyStartPos(tool, a);
                    GadgetNBT.setCopyEndPos(tool, b);
                    for (var pos : BlockPos.betweenClosed(a, b))
                        if (pos.getY() == a.getY() || (pos.getX() == b.getX() && pos.getZ() == b.getZ()))
                            p.level().setBlockAndUpdate(pos, Blocks.OAK_PLANKS.defaultBlockState());
                    p.setItemInHand(InteractionHand.MAIN_HAND, tool);
                    p.containerMenu.broadcastChanges();
                });
            }
            case 1 -> {
                pencil(mc);
                var screen = (BoundsScreen)mc.screen;
                int x = screen.width / 2 - 18, y = screen.height - 96;
                screen.mouseClicked(x, y, 0);
                if (!screen.draft.end().equals(b.east())) throw new AssertionError("Left expansion");
                screen.mouseClicked(10, 10, 1);
                screen.mouseDragged(370, 10, 1, 360, 0);
                screen.mouseReleased(370, 10, 1);
            }
            case 2 -> {
                var screen = (BoundsScreen)mc.screen;
                if (screen.face(1) != Direction.EAST || !GadgetNBT.getCopyEndPos(held).equals(b))
                    throw new AssertionError("Turn or premature update");
                screen.onClose();
                mc.player.setYRot(0);
            }
            case 3 -> {
                if (!GadgetNBT.getCopyEndPos(held).equals(b)) throw new AssertionError("Cancel");
                pencil(mc);
                var screen = (BoundsScreen)mc.screen;
                screen.mouseClicked(screen.width / 2 - 18, screen.height - 96, 0);
                mc.setLastInputType(InputType.KEYBOARD_TAB);
                screen.setFocused(screen.children().get(1));
            }
            case 4 -> {
                Screenshot.grab(mc.gameDirectory, standard ? "bounds-copy.png" : "bounds-tsu.png",
                        mc.getMainRenderTarget(), System.out::println);
                mc.screen.mouseClicked(mc.screen.width / 2 + 60, mc.screen.height - 21, 0);
                ClientSmoke.stage = standard ? 13 : 12;
            }
        }
    }

    static void verify(Minecraft mc) {
        var held = mc.player.getMainHandItem();
        if (!GadgetNBT.getCopyEndPos(held).equals(b.east()) || !GadgetNBT.getCopyStartPos(held).equals(a))
            throw new AssertionError("Server corners " + GadgetNBT.getCopyEndPos(held));
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        int count = server.submit(() -> {
            var actual = server.getPlayerList().getPlayer(id).getMainHandItem();
            var source = actual.getItem() instanceof Blueprint.Gadget ? GadgetCopy.buffer(actual) : actual;
            var data = com.direwolf20.buildinggadgets2.common.worlddata.BG2Data.get(server.overworld());
            return data.getCopyPasteList(GadgetNBT.getUUID(source), false).size();
        }).join();
        if (count != 8 * 4 * 5) throw new AssertionError("Server copied " + count);
        System.out.println("Blueprint bounds PASSED " + held.getItem() + " cells=" + count);
        ClientSmoke.stage = ClientSmoke.stage == 12 ? 6 : 24;
    }
}
