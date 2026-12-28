package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.List;

final class DecorSmoke {
    private static ArrayList<StatePos> sail() {
        var result = new ArrayList<StatePos>();
        for (var point : BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(4, 3, 0))) {
            int y = point.getY(), x = point.getX();
            String name = switch (y) {
                case 0 -> "vanilla_slab_compat";
                case 1 -> "vanilla_stairs_compat";
                case 2 -> "panel";
                default -> "shingle";
            };
            var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("domum_ornamentum:" + name));
            var parts = new java.util.HashMap<ResourceLocation, net.minecraft.world.level.block.Block>();
            for (var slot : ((com.ldtteam.domumornamentum.block.IMateriallyTexturedBlock)block).getComponents())
                parts.put(slot.getId(), y == 3 ? slot.getDefault() : x == 0 || x == 4 ? Blocks.WHITE_WOOL : Blocks.CYAN_WOOL);
            result.add(new DecorCell(new StatePos(block.defaultBlockState(), point.immutable()), parts));
        }
        return result;
    }

    private static ArrayList<StatePos> display() {
        var shapes = List.of("framedblocks:framed_corner_slope", "framedblocks:framed_double_corner",
                "framedblocks:framed_double_slope", "framedblocks:framed_inner_corner_slope",
                "copycats:copycat_slope", "copycats:copycat_corner_slice");
        var result = new ArrayList<StatePos>();
        for (var point : BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(4, 0, 2))) {
            var pos = point.immutable();
            if (pos.getX() % 2 != 0 || pos.getZ() == 1) {
                result.add(new StatePos(Blocks.AIR.defaultBlockState(), pos));
                continue;
            }
            int index = pos.getX() / 2 + 3 * pos.getZ() / 2;
            var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(shapes.get(index)));
            var state = block.defaultBlockState().rotate(Rotation.CLOCKWISE_90);
            var first = (index < 4 ? Blocks.BRICKS : Blocks.PRISMARINE_BRICKS).defaultBlockState();
            var second = index == 1 || index == 2 ? Blocks.OAK_PLANKS.defaultBlockState() : DecorCell.EMPTY;
            result.add(new DecorCell(new StatePos(state, pos), first, second, List.of()));
        }
        return result;
    }

    // Координаты штатного QA-окна 1440 × 900 при масштабе 2.
    private static void pivot(Minecraft mc, LibraryScreen screen) {
        switch (++ClientSmoke.stage) {
            case 4 -> {
                if (Boolean.getBoolean("blueprint.me") && !screen.mouseClicked(587, 51, 2))
                    throw new AssertionError("Middle click missed ME row");
            }
            case 5 -> click(mc, screen, 445, 199);
            case 6 -> {
                Screenshot.grab(mc.gameDirectory, "pivot-3d.png", mc.getMainRenderTarget(), System.out::println);
                screen.mouseClicked(293, 398, 0);
            }
            case 7 -> click(mc, screen, 405, 231);
            case 8 -> {
                Screenshot.grab(mc.gameDirectory, "pivot-layer.png", mc.getMainRenderTarget(), System.out::println);
                screen.mouseClicked(405, 417, 0);
            }
            case 10 -> throw new AssertionError("Pivot not applied");
        }
    }

    private static void click(Minecraft mc, LibraryScreen screen, int x, int y) {
        var graphics = new net.minecraft.client.gui.GuiGraphics(mc, mc.renderBuffers().bufferSource());
        screen.render(graphics, x, y, 0);
        graphics.flush();
        if (!screen.click(x, y, 0, true)) throw new AssertionError("Missed pivot " + x + " " + y);
    }

    static void run(Minecraft mc) {
        if (ClientSmoke.stage == 1 && mc.screen == null) {
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            ClientSmoke.stage++;
            server.execute(() -> {
                var player = server.getPlayerList().getPlayer(id);
                var tool = new ItemStack(BuiltInRegistries.ITEM.get(
                        ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
                player.setItemInHand(InteractionHand.MAIN_HAND, tool);
                if (Boolean.getBoolean("blueprint.me")) MeSmoke.addTerminal(player);
                var catalog = Catalog.get(server, GadgetNBT.getUUID(tool));
                boolean domum = Boolean.getBoolean("blueprint.domum");
                var row = catalog.create("", domum ? "Парус · Domum" : "Углы и скаты", false);
                var cells = domum ? sail() : display();
                try {
                    catalog.store(row, BG2Data.statePosListToNBTMapArray(cells));
                    catalog.rows.put(row.getString("id"), row);
                    new GadgetStorage(tool, BG2Data.get(server.overworld())).activate(row, cells);
                    catalog.setDirty();
                } catch (java.io.IOException error) {
                    throw new java.io.UncheckedIOException(error);
                }
                var anchor = player.blockPosition().offset(-2, -1, 3);
                GadgetNBT.setAnchorPos(tool, anchor);
                player.teleportTo(player.getX(), player.getY() + 3, player.getZ());
                player.getAbilities().flying = true;
                player.onUpdateAbilities();
                Library.open(player, tool, 2);
            });
        } else if (Boolean.getBoolean("blueprint.pivot") && mc.screen instanceof LibraryScreen screen) {
            pivot(mc, screen);
        } else if (ClientSmoke.stage >= 5) {
            mc.player.setXRot(43);
            mc.player.setYRot(0);
            if (Boolean.getBoolean("blueprint.pivot")) {
                if (++ClientSmoke.stage == 12) {
                    var cells = com.direwolf20.buildinggadgets2.common.worlddata.BG2DataClient
                            .getLookupFromUUID(GadgetNBT.getUUID(mc.player.getMainHandItem()));
                    if (cells == null || !cells.getFirst().pos.equals(new BlockPos(-2, 0, -1)))
                        throw new AssertionError("Wrong pivot in ghost");
                    System.out.println("Blueprint pivot PASSED");
                    ClientSmoke.stage = 24;
                }
            } else if (++ClientSmoke.stage == 9) {
                if (Boolean.getBoolean("blueprint.domum")) {
                    var cells = com.direwolf20.buildinggadgets2.common.worlddata.BG2DataClient
                            .getLookupFromUUID(GadgetNBT.getUUID(mc.player.getMainHandItem()));
                    if (cells == null || cells.stream().filter(c -> c instanceof DecorCell d && !d.parts.isEmpty()).count() != 20)
                        throw new AssertionError("Domum ghost lost textures");
                    System.out.println("Domum preview PASSED");
                }
                Screenshot.grab(mc.gameDirectory, Boolean.getBoolean("blueprint.domum") ? "domum-world.png" : "decor-world.png",
                        mc.getMainRenderTarget(), System.out::println);
                ClientSmoke.stage = 24;
            }
        } else if (mc.screen instanceof LibraryScreen && ++ClientSmoke.stage == 5) {
            Screenshot.grab(mc.gameDirectory, Boolean.getBoolean("blueprint.domum") ? "domum.png" : "decor.png", mc.getMainRenderTarget(), System.out::println);
            mc.screen.onClose();
        }
    }
}
