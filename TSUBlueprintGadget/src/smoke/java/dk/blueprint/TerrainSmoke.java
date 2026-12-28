package dk.blueprint;

import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.modes.Copy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

final class TerrainSmoke {
    private static BlockPos a, b;
    static void run(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        switch (ClientSmoke.stage) {
            case 1 -> {
                if (mc.screen != null || !mc.level.hasChunkAt(mc.player.blockPosition())
                        || !mc.player.onGround()) return;
                mc.player.setYRot(0);
                mc.player.setXRot(30);
                server.submit(() -> {
                    var p = server.getPlayerList().getPlayer(id);
                    a = p.blockPosition().offset(-6, 0, 5);
                    b = a.offset(12, 6, 11);
                    var level = p.serverLevel();
                    for (var point : BlockPos.betweenClosed(a.offset(-9,-1,-3), b.offset(9,0,6))) {
                        int x = point.getX() - a.getX();
                        int z = point.getZ() - a.getZ();
                        boolean edge = x < 0 || x > 12 || z < 0 || z > 11;
                        int top = edge ? Math.clamp((int)Math.floor(.52*z + 1.4*Math.cos(x*.35)
                                + .65*Math.sin((x + z)*.6) - .6), -1, 6) : -1;
                        level.setBlockAndUpdate(point, (point.getY() < a.getY() + top
                                ? Blocks.DIRT : point.getY() == a.getY() + top ? Blocks.GRASS_BLOCK : Blocks.AIR).defaultBlockState());
                    }
                    p.getAbilities().flying = true;
                    p.onUpdateAbilities();
                    p.teleportTo(p.getX(), a.getY() + 9, p.getZ());
                    var tool = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("blueprint_gadget:blueprint_gadget")));
                    GadgetNBT.setMode(tool, new Copy());
                    GadgetNBT.getUUID(tool);
                    GadgetNBT.setCopyStartPos(tool, a.west());
                    GadgetNBT.setCopyEndPos(tool, b.east());
                    p.setItemInHand(InteractionHand.MAIN_HAND, tool);
                    p.containerMenu.broadcastChanges();
                }).join();
                ClientSmoke.stage++;
            }
            case 2 -> {
                if (!GadgetMode.COPYING.matches(mc.player.getMainHandItem())) return;
                mc.player.setYRot(0);
                mc.player.setXRot(30);
                ConstructionSmoke.openMenu(mc, mc.player.getMainHandItem());
                var tab = mc.screen.children().stream().filter(w -> w instanceof Button button
                        && button.getMessage().getString().equals(UiFrame.tr("terrain.title")))
                        .map(w -> (Button)w).findFirst().orElseThrow();
                var icon = ((RadialButton)tab).item;
                if (icon == null || !GadgetMode.TERRAIN.matches(icon))
                    throw new AssertionError("Wrong terrain icon");
                var renderer = mc.getItemRenderer();
                var model = renderer.getModel(icon, mc.level, mc.player, 0);
                if (model == mc.getModelManager().getMissingModel()
                        || model == renderer.getModel(mc.player.getMainHandItem(), mc.level, mc.player, 0))
                    throw new AssertionError("Missing or repeated terrain model");
                mc.screen.mouseClicked(tab.getX()+5,tab.getY()+5,0);
                ClientSmoke.stage++;
            }
            case 3 -> {
                if (!(mc.screen instanceof TerrainScreen)) throw new AssertionError("Missing terrain tab");
                Screenshot.grab(mc.gameDirectory, "terrain-tab.png", mc.getMainRenderTarget(), System.out::println);
                mc.screen.onClose();
                server.submit(() -> {
                    var p = server.getPlayerList().getPlayer(id);
                    var tool = p.getMainHandItem();
                    TerrainMode.select(p, tool, a, false);
                    TerrainMode.select(p, tool, b, true);
                    if (!GadgetNBT.getCopyStartPos(tool).equals(a.west()) || !GadgetNBT.getCopyEndPos(tool).equals(b.east()))
                        throw new AssertionError("Copy bounds overwritten");
                    p.containerMenu.broadcastChanges();
                }).join();
                ClientSmoke.stage++;
            }
            case 4 -> {
                mc.setScreen(new com.direwolf20.buildinggadgets2.client.screen.ModeRadialMenu(mc.player.getMainHandItem()));
                ClientSmoke.stage++;
            }
            case 5 -> {
                if (mc.screen.children().stream().noneMatch(w -> w instanceof Button button
                        && button.getMessage().getString().equals(UiFrame.tr("terrain.apply")))) {
                    if (++wait == 4) Screenshot.grab(mc.gameDirectory, "terrain-wait.png", mc.getMainRenderTarget(), System.out::println);
                    if (wait > 8) throw new AssertionError("Terrain quote missing");
                    return;
                }
                Screenshot.grab(mc.gameDirectory, "terrain.png", mc.getMainRenderTarget(), System.out::println);
                if (TerrainMode.stoneOnly(mc.player.getMainHandItem())) throw new AssertionError("Default material");
                mc.screen.mouseClicked(mc.screen.width / 2 + 65, mc.screen.height - 127, 0);
                ClientSmoke.stage++;
            }
            case 6 -> {
                if (!TerrainMode.stoneOnly(mc.player.getMainHandItem())) throw new AssertionError("Material not synced");
                Screenshot.grab(mc.gameDirectory, "terrain-stone.png", mc.getMainRenderTarget(), System.out::println);
                server.submit(() -> {
                    if (!server.overworld().getBlockState(a.south(9)).isAir()) throw new AssertionError("Premature backfill");
                }).join();
                mc.screen.mouseClicked(mc.screen.width / 2 + 60, mc.screen.height - 21, 0);
                ClientSmoke.stage++;
            }
            case 7 -> {
                int count = server.submit(() -> {
                    var level = server.overworld();
                    if (level.getBlockState(a.south(9)).isAir()) throw new AssertionError("Missing slope");
                    return (int)BlockPos.betweenClosedStream(a, b).filter(p -> level.getBlockState(p).is(Blocks.COBBLESTONE)).count();
                }).join();
                if (++settle < 4) return;
                if (count != 403) throw new AssertionError("Expected 403 cobblestone, got " + count);
                Screenshot.grab(mc.gameDirectory, "terrain-filled.png", mc.getMainRenderTarget(), System.out::println);
                System.out.println("Blueprint terrain PASSED cobble=" + count);
                ClientSmoke.stage = 24;
            }
        }
    }
    private static int settle, wait;
}
