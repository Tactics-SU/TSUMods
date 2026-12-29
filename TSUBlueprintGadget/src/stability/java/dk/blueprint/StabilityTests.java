package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.events.ServerTickHandler;
import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.BuildingUtils;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.*;
import java.util.*;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class StabilityTests {
    private static final InteractionHand HAND = InteractionHand.MAIN_HAND;

    private record Trial(ServerPlayer owner, ItemStack tool, BlockPos origin, int initial) {
        void click() {
            GadgetNBT.setAnchorPos(tool, origin.below());
            tool.use(owner.level(), owner, HAND);
        }

        int used() { return initial - BuildingUtils.getEnergyStored(tool); }

        int placed() {
            int n = 0;
            for (int i = 0; i < 192; i++)
                if (owner.level().getBlockState(origin.offset(offset(i))).is(Blocks.STONE)) n++;
            return n;
        }

        void untouched(GameTestHelper h) {
            h.assertTrue(used() == 0 && placed() == 0 && GadgetNBT.peekUndoList(tool) == null
                    && owner.getInventory().countItem(Items.STONE) == 192, "cancelled operation changed state");
        }
    }

    private static BlockPos offset(int i) {
        return new BlockPos(i % 20, i / 400, i / 20 % 20);
    }

    private static Trial setup(GameTestHelper h, String name, int x, int energy) {
        return setup(h, name, x, energy, 192);
    }

    private static Trial setup(GameTestHelper h, String name, int x, int energy, int solid) {
        return setup(h, name, x, energy, solid, 100_000);
    }

    private static Trial setup(GameTestHelper h, String name, int x, int energy, int solid, int size) {
        var p = BlueprintTests.survival(h, name);
        // GameTest allocates only the small template. Separate oversized fixtures vertically.
        int y = switch (name) {
            case "Repeat" -> 48;
            case "Interrupted" -> 55;
            case "OverlapA", "OverlapB" -> 62;
            case "Dense" -> 90;
            case "PartialA", "PartialB" -> 76;
            default -> 69;
        };
        var origin = h.absolutePos(new BlockPos(x, y, 0));
        p.setPos(origin.west(2).getCenter());
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("blueprint_gadget:blueprint_gadget")));
        p.setItemInHand(HAND, tool);
        for (int i = 1; i <= 3; i++) p.getInventory().setItem(i, new ItemStack(Items.STONE, 64));
        var cells = new ArrayList<StatePos>(size);
        for (int i = 0; i < size; i++)
            cells.add(new StatePos((i < solid ? Blocks.STONE : Blocks.AIR).defaultBlockState(), offset(i)));
        var row = new CompoundTag();
        row.putString("id", UUID.randomUUID().toString());
        row.putString("name", name);
        new GadgetStorage(tool, BG2Data.get(p.server.overworld())).activate(row, cells);
        if (!GadgetNBT.getPasteReplace(tool))
            GadgetNBT.toggleSetting(tool, GadgetNBT.ToggleableSettings.PASTE_REPLACE.getName());
        tool.getCapability(Capabilities.EnergyStorage.ITEM).receiveEnergy(energy, false);
        var trial = new Trial(p, tool, origin, BuildingUtils.getEnergyStored(tool));
        h.assertTrue(trial.placed() == 0, "dirty test area " + name);
        return trial;
    }

    @GameTest(template = "empty", batch = "denseStop", timeoutTicks = 900)
    public static void stopDenseQueue(GameTestHelper h) {
        var t = setup(h, "Dense", 0, 0, 100_000);
        t.owner.setGameMode(GameType.CREATIVE);
        long click = System.nanoTime();
        t.click();
        System.out.println("STABILITY dense clickMs=" + (System.nanoTime() - click) / 1e6);
        h.runAfterDelay(1, new Runnable() {
            int age;
            long previous = System.nanoTime();
            long longest;

            @Override public void run() {
                long now = System.nanoTime();
                longest = Math.max(longest, now - previous);
                previous = now;
                h.assertTrue(++age < 600, "dense queue timeout");
                var id = GadgetNBT.peekUndoList(t.tool);
                var job = ServerTickHandler.buildMap.get(id);
                if (job == null || job.actuallyBuildList.size() < 500) {
                    h.runAfterDelay(1, () -> run());
                    return;
                }
                System.out.println("STABILITY dense age=" + age + " longestIntervalMs=" + longest / 1e6
                        + " queued=" + job.originalSize + " done=" + job.actuallyBuildList.size());
                h.assertTrue(job.originalSize == 100_000, "truncated queue");
                long start = System.nanoTime();
                ((Blueprint.Gadget) t.tool.getItem()).undo(h.getLevel(), t.owner, t.tool);
                System.out.println("STABILITY dense undoMs=" + (System.nanoTime() - start) / 1e6);
                h.runAfterDelay(260, () -> {
                    int remaining = 0;
                    for (int i = 0; i < 100_000; i++)
                        if (!h.getLevel().getBlockState(t.origin.offset(offset(i))).isAir()) remaining++;
                    System.out.println("STABILITY dense remaining=" + remaining);
                    h.assertTrue(!ServerTickHandler.buildMap.containsKey(id) && remaining == 0, "unfinished undo");
                    h.succeed();
                });
            }
        });
    }

    @GameTest(template = "empty", batch = "pasteInterrupt", timeoutTicks = 500)
    public static void interruptAndRetry(GameTestHelper h) {
        var t = setup(h, "Interrupted", 0, 20000);
        for (int i = 0; i < 5; i++) {
            t.click();
            ((Blueprint.Gadget) t.tool.getItem()).undo(h.getLevel(), t.owner, t.tool);
        }
        t.untouched(h);
        t.click();
        t.owner.getInventory().selected = 1;
        h.runAfterDelay(10, () -> {
            t.untouched(h);
            t.owner.getInventory().selected = 0;
            t.click();
            t.owner.setGameMode(GameType.SPECTATOR);
        });
        h.runAfterDelay(20, () -> {
            t.untouched(h);
            t.owner.setGameMode(GameType.SURVIVAL);
            for (int i = 0; i < 4; i++) t.click();
        });
        h.runAfterDelay(350, () -> {
            int fee = BuildingUtils.getEnergyCost(t.tool);
            System.out.println("STABILITY retry placed=" + t.placed() + " FE=" + t.used());
            h.assertTrue(t.placed() == 192 && t.used() == 192 * fee
                    && t.owner.getInventory().countItem(Items.STONE) == 0, "retry or duplicate charge");
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "repeatDuringBuild", timeoutTicks = 600)
    public static void repeatDuringBuild(GameTestHelper h) {
        var t = setup(h, "Repeat", 0, 20000);
        for (int i = 4; i <= 6; i++) t.owner.getInventory().setItem(i, new ItemStack(Items.STONE, 64));
        t.click();
        h.runAfterDelay(1, new Runnable() {
            int age;
            @Override public void run() {
                h.assertTrue(++age < 150, "first queue timeout");
                var job = ServerTickHandler.buildMap.get(GadgetNBT.peekUndoList(t.tool));
                if (job == null || job.actuallyBuildList.size() < 15) {
                    h.runAfterDelay(1, () -> run());
                    return;
                }
                t.click();
                h.runAfterDelay(350, () -> {
                    int used = 384 - t.owner.getInventory().countItem(Items.STONE);
                    System.out.println("STABILITY repeat placed=" + t.placed() + " items=" + used + " FE=" + t.used());
                    h.assertTrue(t.placed() == 192 && used == 192 && t.used() == 192 * BuildingUtils.getEnergyCost(t.tool),
                            "repeat during active queue");
                    h.succeed();
                });
            }
        });
    }

    @GameTest(template = "empty", batch = "pasteOverlap", timeoutTicks = 500)
    public static void overlappingPlans(GameTestHelper h) {
        var a = setup(h, "OverlapA", 0, 20000);
        var b = setup(h, "OverlapB", 0, 20000);
        a.click();
        b.click();
        h.runAfterDelay(350, () -> {
            int used = 384 - a.owner.getInventory().countItem(Items.STONE) - b.owner.getInventory().countItem(Items.STONE);
            int dropped = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(a.origin.getCenter(), a.origin.offset(20, 1, 20).getCenter()).inflate(24, 50, 24))
                    .stream().mapToInt(e -> e.getItem().is(Items.STONE) ? e.getItem().getCount() : 0).sum();
            System.out.println("STABILITY overlap placed=" + a.placed() + " items=" + used + " FE=" + (a.used() + b.used())
                    + " dropped=" + dropped);
            h.assertTrue(a.placed() == 192 && used == 192 && dropped == 0, "overlap material balance");
            for (var t : List.of(a, b)) {
                int consumed = 192 - t.owner.getInventory().countItem(Items.STONE);
                h.assertTrue(t.used() == consumed * BuildingUtils.getEnergyCost(t.tool), "overlap FE per player");
            }
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "partialOverlap", timeoutTicks = 300)
    public static void partialOverlap(GameTestHelper h) {
        var a = setup(h, "PartialA", 0, 20000, 16, 16);
        var b = setup(h, "PartialB", 8, 20000, 16, 16);
        // The small GameTest template does not keep all 24 positions ticking for BG2 animations.
        var level = h.getLevel();
        var forced = new ArrayList<net.minecraft.world.level.ChunkPos>();
        for (var chunk : net.minecraft.world.level.ChunkPos.rangeClosed(
                new net.minecraft.world.level.ChunkPos(a.origin),
                new net.minecraft.world.level.ChunkPos(a.origin.east(23))).toList()) {
            if (level.setChunkForced(chunk.x, chunk.z, true)) forced.add(chunk);
        }
        h.runAfterDelay(5, () -> {
            a.click();
            b.click();
        });
        h.runAfterDelay(155, () -> {
            try {
                for (int i = 0; i < 24; i++)
                    h.assertTrue(level.getBlockState(a.origin.east(i)).is(Blocks.STONE), "gap at " + i);
                int consumed = 384 - a.owner.getInventory().countItem(Items.STONE)
                        - b.owner.getInventory().countItem(Items.STONE);
                System.out.println("STABILITY partial placed=24 items=" + consumed + " FE=" + (a.used() + b.used()));
                h.assertTrue(consumed == 24 && a.used() + b.used() == 24 * BuildingUtils.getEnergyCost(a.tool),
                        "partial overlap balance");
                h.succeed();
            } finally {
                for (var chunk : forced) level.setChunkForced(chunk.x, chunk.z, false);
            }
        });
    }

    @GameTest(template = "empty", batch = "pasteParallel", timeoutTicks = 500)
    public static void parallelLimitedEnergy(GameTestHelper h) {
        var a = setup(h, "LowPower", 0, 3250);
        var b = setup(h, "NormalPower", 34, 20000);
        a.click();
        b.click();
        h.runAfterDelay(350, () -> {
            for (var t : List.of(a, b)) {
                int fee = BuildingUtils.getEnergyCost(t.tool);
                int n = t.placed();
                System.out.println("STABILITY parallel placed=" + n + " FE=" + t.used());
                h.assertTrue(n == Math.min(192, t.initial / fee) && t.used() == n * fee
                        && t.owner.getInventory().countItem(Items.STONE) == 192 - n, "player balance");
                h.assertTrue(!ServerTickHandler.buildMap.containsKey(GadgetNBT.peekUndoList(t.tool)), "stale queue");
            }
            h.succeed();
        });
    }
}
