package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.simibubi.create.content.trains.track.*;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

final class RailSmoke {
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
                var catalog = Catalog.get(server, GadgetNBT.getUUID(tool));
                boolean grade = Boolean.getBoolean("blueprint.grade");
                var row = catalog.create("", grade ? "Уклон 1:6" : "Поворот 90°", false);
                var track = TrackMaterial.ANDESITE.getBlock();
                var cells = new ArrayList<StatePos>();
                var a = new BlockPos(2, 0, 0);
                var b = grade ? a.offset(25, 3, 0) : new BlockPos(7, 0, 5);
                for (var pos : BlockPos.betweenClosed(BlockPos.ZERO, b.south(2))) {
                    var state = Blocks.AIR.defaultBlockState();
                    if (pos.getY() == 0 && pos.getZ() == 0 && pos.getX() <= 2 || grade && pos.equals(b))
                        state = track.defaultBlockState().setValue(TrackBlock.SHAPE, TrackShape.XO);
                    if (!grade && pos.getX() == 7 && pos.getZ() >= 5)
                        state = track.defaultBlockState().setValue(TrackBlock.SHAPE, TrackShape.ZO);
                    if (pos.equals(a) || pos.equals(b)) state = state.setValue(TrackBlock.HAS_BE, true);
                    cells.add(new StatePos(state, pos.immutable()));
                }
                var up = new Vec3(0, 1, 0);
                var arc = new RailPlan.Arc(
                        new RailPlan.End(a, new Vec3(.5, -.4375, 0), new Vec3(1, 0, 0), up),
                        grade ? new RailPlan.End(b, new Vec3(-.5, -.4375, 0), new Vec3(-1, 0, 0), up)
                                : new RailPlan.End(b, new Vec3(0, -.4375, -.5), new Vec3(0, 0, -1), up),
                        TrackMaterial.ANDESITE.id.toString(), false, 0, 0, grade ? new RailPlan.Grade(4, 12 | 2 << 8 | 6 << 24) : null);
                try {
                    var plan = new RailPlan(cells, List.of(arc));
                    catalog.store(row, BG2Data.statePosListToNBTMapArray(plan));
                    catalog.rows.put(row.getString("id"), row);
                    new GadgetStorage(tool, BG2Data.get(server.overworld())).activate(row, plan);
                    catalog.setDirty();
                } catch (java.io.IOException error) {
                    throw new java.io.UncheckedIOException(error);
                }
                var anchor = player.blockPosition().offset(grade ? -14 : -4, 0, grade ? 10 : 3);
                GadgetNBT.setAnchorPos(tool, anchor);
                player.teleportTo(player.getX(), player.getY() + (grade ? 14 : 8), player.getZ());
                player.getAbilities().flying = true;
                player.onUpdateAbilities();
                Library.open(player, tool, 2);
            });
        } else if (ClientSmoke.stage >= 5) {
            mc.player.setXRot(48);
            mc.player.setYRot(0);
            if (++ClientSmoke.stage == 9) {
                Screenshot.grab(mc.gameDirectory, "rail-world.png",
                        mc.getMainRenderTarget(), System.out::println);
                BoundsSmoke.clickPencil(mc);
                if (!(mc.screen instanceof OffsetScreen s)
                        || !s.mouseClicked(s.width / 2 - 65, s.height - 95, 0)
                        || !s.mouseClicked(s.width / 2 - 65, s.height - 55, 0))
                    throw new AssertionError("Rail offset controls");
            } else if (ClientSmoke.stage == 11) {
                Screenshot.grab(mc.gameDirectory, "offset-rail.png",
                        mc.getMainRenderTarget(), System.out::println);
                System.out.println("Blueprint rail offset preview PASSED");
                ClientSmoke.stage = 24;
            }
        } else if (mc.screen instanceof LibraryScreen && ++ClientSmoke.stage == 5) {
            Screenshot.grab(mc.gameDirectory, "rail.png", mc.getMainRenderTarget(), System.out::println);
            mc.screen.onClose();
        }
    }
}
