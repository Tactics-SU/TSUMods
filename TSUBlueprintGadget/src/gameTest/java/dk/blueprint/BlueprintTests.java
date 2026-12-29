package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.blockentities.TemplateManagerBE;
import com.direwolf20.buildinggadgets2.common.containers.TemplateManagerContainer;
import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.setup.Registration;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.direwolf20.buildinggadgets2.util.modes.Copy;
import com.mojang.authlib.GameProfile;

import io.netty.channel.embedded.EmbeddedChannel;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.*;

import java.util.*;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class BlueprintTests {
    @GameTest(template = "empty", batch = "largeReplacement", timeoutTicks = 400)
    public static void largeReplacement(GameTestHelper h) {
        var p = survival(h, "Large");
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(0, 40, 0));
        p.setPos(pos.west(2).getCenter());
        p.setGameMode(GameType.CREATIVE);
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("blueprint_gadget:blueprint_gadget")));
        p.setItemInHand(InteractionHand.MAIN_HAND, tool);
        var cells = new ArrayList<StatePos>();
        for (int i = 0; i < 16384; i++)
            cells.add(new StatePos((i == 0 || i >= 16300 ? Blocks.STONE : Blocks.AIR).defaultBlockState(),
                    new BlockPos(i % 16, i / 256, i / 16 % 16)));
        var last = pos.offset(cells.getLast().pos);
        var row = new CompoundTag();
        row.putString("id", UUID.randomUUID().toString());
        row.putString("name", "Replace");
        new GadgetStorage(tool, BG2Data.get(p.server.overworld())).activate(row, cells);
        if (!GadgetNBT.getPasteReplace(tool))
            GadgetNBT.toggleSetting(tool, GadgetNBT.ToggleableSettings.PASTE_REPLACE.getName());
        level.setBlockAndUpdate(pos.east(), Blocks.DIRT.defaultBlockState());
        GadgetNBT.setAnchorPos(tool, pos.below());
        tool.use(level, p, InteractionHand.MAIN_HAND);
        tool.use(level, p, InteractionHand.MAIN_HAND);
        h.assertTrue(level.getBlockState(pos).isAir(), "synchronous paste");
        h.runAfterDelay(130, () -> {
            h.assertTrue(level.getBlockState(pos).is(Blocks.STONE) && level.getBlockState(last).is(Blocks.STONE)
                    && level.getBlockState(pos.east()).isAir(), "replace with air");
            ((Blueprint.Gadget) tool.getItem()).undo(level, p, tool);
            h.runAfterDelay(100, () -> {
                // BG2 paste undo removes the placed blocks. It does not restore excavated terrain.
                h.assertTrue(level.getBlockState(pos).isAir() && level.getBlockState(last).isAir()
                        && GadgetNBT.peekUndoList(tool) == null, "one undo across slices "
                        + level.getBlockState(pos) + " / " + level.getBlockState(last));
                h.succeed();
            });
        });
    }

    // Фиксированная запись формата v1. Не создаём её текущим сериализатором,
    // чтобы перестановка групп не прошла незаметно при одновременной правке чтения и записи.
    @GameTest(template = "empty")
    public static void legacyFrameCosts(GameTestHelper h) {
        var entry = new CompoundTag();
        entry.putInt("i", 0);
        entry.putUUID("ref", UUID.randomUUID());
        entry.putInt("frames", 0x1023);
        var entries = new ListTag();
        entries.add(entry);
        var tag = new CompoundTag();
        tag.put(LootCell.KEY, entries);
        var cells = new ArrayList<StatePos>();
        cells.add(new StatePos(Blocks.STONE.defaultBlockState(), BlockPos.ZERO));
        LootCell.load(tag, cells);

        var cell = (LootCell) cells.getFirst();
        var costs = new HashMap<String, Integer>();
        cell.frameCosts(false, costs::put);
        h.assertTrue(costs.equals(Map.of("minecraft:item_frame", 3, "minecraft:glow_item_frame", 2)),
                "survival frame costs " + costs);
        costs.clear();
        cell.frameCosts(true, costs::put);
        h.assertTrue(costs.equals(Map.of("minecraft:item_frame", 3, "minecraft:glow_item_frame", 3)),
                "creative frame costs " + costs);

        var frames = new ListTag();
        for (int i = 0; i < 6; i++) {
            var frame = new CompoundTag();
            frame.putBoolean("glow", i >= 3);
            if (i == 5) frame.put("item", new CompoundTag());
            frames.add(frame);
        }
        h.assertTrue(LootFrames.counts(frames) == 0x1023, "v1 frame encoding");
        frames.getCompound(0).putBoolean("lootr", true);
        h.assertTrue(LootFrames.counts(frames) == 0x1122, "empty Lootr frame must be creative only");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void previewDepth(GameTestHelper h) {
        // Башня из отчёта, широкая площадка и длинная линия рельсов.
        for (int[] size : new int[][] {{13, 22, 25}, {100, 1, 100}, {1, 1, 500}, {1, 1, 1}}) {
            for (float scale : new float[] {.1f, 10f, 30f, 120f, 1200f}) {
                for (int angle = 0; angle < 360; angle += 15) {
                    var projection = new org.joml.Matrix4f();
                    PreviewSurface.scaleProjection(projection, scale, size[0], size[1], size[2]);
                    float yaw = (float) Math.toRadians(angle);
                    float pitch = yaw * .7f;
                    projection.rotateX(pitch).rotateY(yaw);
                    var original = new org.joml.Matrix4f().scale(scale).rotateX(pitch).rotateY(yaw);
                    for (int i = 0; i < 8; i++) {
                        var p = new org.joml.Vector3f(
                                size[0] * ((i & 1) - .5f), size[1] * (((i >> 1) & 1) - .5f),
                                size[2] * ((i >> 2) - .5f));
                        var screen = projection.transformPosition(new org.joml.Vector3f(p));
                        var old = original.transformPosition(p);
                        h.assertTrue(screen.z > 0 && screen.z < 300, "preview clipped " + screen);
                        h.assertTrue(Math.abs(screen.x - old.x) < .001f && Math.abs(screen.y - old.y) < .001f,
                                "projection moved the cursor target");
                    }
                }
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void tree(GameTestHelper h) {
        var c = Catalog.get(h.getLevel().getServer(), UUID.randomUUID());
        var rootFile = c.create("", "A", false);
        c.rows.put(rootFile.getString("id"), rootFile);
        var outer = c.create("", "Z", true);
        var a = outer.getString("id");
        c.rows.put(a, outer);
        var inner = c.create(a, "B", true);
        var b = inner.getString("id");
        c.rows.put(b, inner);
        for (int i = 0; i < 40; i++) {
            var item = c.create(b, "file" + i, false);
            c.rows.put(item.getString("id"), item);
        }
        var req = new CompoundTag();
        var out = new CompoundTag();
        c.page(req, out);
        var list = out.getList("rows", 10);
        h.assertTrue(
                list.size() == 2 && list.getCompound(0).getString("id").equals(a), "folders first");
        req.putString("parent", b);
        req.putString("anchor", c.named(b, "file9").getString("id"));
        c.page(req, out);
        list = out.getList("rows", 10);
        h.assertTrue(
                out.getInt("page") == 1
                        && list.getCompound(0).getBoolean("open")
                        && list.getCompound(1).getString("id").equals(b)
                        && list.getCompound(2).getInt("depth") == 2,
                "continued tree");
        req.putString("parent", a);
        c.page(req, out);
        list = out.getList("rows", 10);
        h.assertTrue(
                list.size() == 3
                        && !list.getCompound(1).getBoolean("open")
                        && list.getCompound(2).getInt("depth") == 0,
                "collapse nested folder");
        req.putString("q", "B");
        c.page(req, out);
        h.assertTrue(out.getInt("total") == 1, "local search");
        h.succeed();
    }

    static ServerPlayer survival(GameTestHelper h, String name) {
        var level = h.getLevel();
        var cookie =
                CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), name), false);
        var p =
                new ServerPlayer(
                        level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        // No remote client negotiates mod packets (including Lootr's close_cart).
        var mods = net.neoforged.fml.ModList.get();
        if (mods.isLoaded("create") || mods.isLoaded("ae2") || mods.isLoaded("lootr")) {
            new net.minecraft.server.network.ServerGamePacketListenerImpl(
                    level.getServer(), connection, p, cookie) {
                @Override
                public void send(net.minecraft.network.protocol.Packet<?> packet) {}

                @Override
                public void send(
                        net.minecraft.network.protocol.Packet<?> packet,
                        net.minecraft.network.PacketSendListener listener) {}
            };
            try {
                var field =
                        net.minecraft.server.players.PlayerList.class.getDeclaredField(
                                "playersByUUID");
                field.setAccessible(true);
                // BG2 resolves queued builds by player UUID on each tick.
                var players =
                        (Map<UUID, ServerPlayer>) field.get(level.getServer().getPlayerList());
                players.put(p.getUUID(), p);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        } else level.getServer().getPlayerList().placeNewPlayer(connection, p, cookie);
        p.setGameMode(GameType.SURVIVAL);
        h.assertTrue(!p.isCreative(), "survival player required");
        return p;
    }

    @GameTest(template = "empty", timeoutTicks = 160)
    public static void roundtrip(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var p = survival(h, "Builder");
        p.setGameMode(GameType.SURVIVAL);
        var checkpoint =
                level.getServer()
                        .getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                        .resolve("blueprint-test-stack.nbt");
        if (java.nio.file.Files.exists(checkpoint)) {
            var saved =
                    net.minecraft.nbt.NbtIo.readCompressed(
                            checkpoint, net.minecraft.nbt.NbtAccounter.create(1 << 20));
            var restored = ItemStack.parse(level.registryAccess(), saved).orElseThrow();
            var previous = Catalog.get(level.getServer(), GadgetNBT.getUUID(restored));
            h.assertTrue(previous.rows.size() == 2 && Library.active(restored), "restart metadata");
            for (var row : previous.rows.values())
                h.assertTrue(
                        !BG2Data.statePosListFromNBTMapArray(previous.read(row)).isEmpty(),
                        "restart model");
            h.assertTrue(
                    BG2Data.get(level.getServer().overworld())
                                    .getCopyPasteList(GadgetNBT.getUUID(restored), false)
                            != null,
                    "restart active");
            System.out.println(
                    "Blueprint restart: restored catalog, both models and active BG2 data");
        }
        var pos = h.absolutePos(new BlockPos(1, 1, 1));
        p.setPos(pos.getX() + 2, pos.getY(), pos.getZ());
        level.setBlockAndUpdate(pos, Registration.TemplateManager.get().defaultBlockState());
        var be = (TemplateManagerBE) level.getBlockEntity(pos);
        var menu = new TemplateManagerContainer(10, p.getInventory(), be);
        p.containerMenu = menu;
        var stack =
                new ItemStack(
                        BuiltInRegistries.ITEM.get(
                                ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
        var gadget = (Blueprint.Gadget) stack.getItem();
        h.assertTrue(menu.getSlot(0).mayPlace(stack), "manager rejects gadget");
        menu.getSlot(0).set(stack);
        var bg = BG2Data.get(level.getServer().overworld());
        var cat = Catalog.get(level.getServer(), GadgetNBT.getUUID(stack));
        var req = new CompoundTag();
        var out = new CompoundTag();
        for (var block : List.of(Blocks.STONE, Blocks.OAK_PLANKS)) {
            var template = new ItemStack(Registration.Template.get());
            GadgetNBT.setTemplateName(template, block.getDescriptionId());
            GadgetNBT.setCopyUUID(template);
            var original =
                    new ArrayList<>(
                            List.of(new StatePos(block.defaultBlockState(), BlockPos.ZERO)));
            bg.addToCopyPaste(GadgetNBT.getUUID(template), original);
            var before = template.copy();
            menu.getSlot(1).set(template);
            var lib = new Library(p, stack, 1);
            h.assertTrue(lib.accessible(p), "manager access");
            h.assertTrue(lib.apply(p, req, out, "load"), "load");
            h.assertTrue(ItemStack.matches(before, menu.getSlot(1).getItem()), "template changed");
            h.assertTrue(
                    bg.getCopyPasteList(GadgetNBT.getUUID(stack), false).getFirst()
                            != original.getFirst(),
                    "aliased");
            var duplicate = new CompoundTag();
            lib.apply(p, req, duplicate, "load");
            h.assertTrue(duplicate.contains("conflict"), "duplicate silently replaced");
        }
        h.assertTrue(cat.rows.size() == 2, "two entries");
        var first = cat.rows.keySet().iterator().next();
        req.putString("id", first);
        menu.getSlot(1).set(new ItemStack(Registration.Redprint.get()));
        h.assertTrue(!new Library(p, stack, 1).apply(p, req, out, "load"), "redprint");
        menu.getSlot(1).set(new ItemStack(Items.PAPER));
        var save = new Library(p, stack, 0);
        h.assertTrue(
                !save.apply(p, new CompoundTag(), out, "select")
                        && menu.getSlot(1).getItem().is(Items.PAPER),
                "paper lost");
        h.assertTrue(save.apply(p, req, out, "select"), "save");
        var paper = menu.getSlot(1).getItem();
        h.assertTrue(
                paper.is(Registration.Template.get())
                        && bg.getCopyPasteList(GadgetNBT.getUUID(paper), false)
                                .getFirst()
                                .state
                                .is(Blocks.STONE),
                "wrong export");
        menu.getSlot(0).set(ItemStack.EMPTY);
        p.containerMenu = p.inventoryMenu;
        p.setItemInHand(InteractionHand.MAIN_HAND, stack);
        var mobile = new Library(p, stack, 2);
        h.assertTrue(mobile.apply(p, req, out, "preview"), "preview");
        h.assertTrue(mobile.apply(p, req, out, "select"), "select");
        net.minecraft.nbt.NbtIo.writeCompressed(
                (CompoundTag) stack.save(level.registryAccess()), checkpoint);
        var other = survival(h, "SecondBuilder");
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        other.setItemInHand(InteractionHand.MAIN_HAND, stack);
        h.assertTrue(!mobile.accessible(p), "old owner access");
        var transferred = new Library(other, stack, 2);
        h.assertTrue(
                transferred.accessible(other) && transferred.apply(other, req, out, "select"),
                "transfer");
        other.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        p.setItemInHand(InteractionHand.MAIN_HAND, stack);
        h.assertTrue(GadgetNBT.getMode(stack).getId().getPath().equals("paste"), "default mode");
        GadgetNBT.setMode(stack, new Copy());
        h.assertTrue(GadgetMode.COPYING.matches(stack) && !mobile.accessible(p), "copy mode");
        GadgetNBT.setMode(stack, Construction.lastShape(stack));
        h.assertTrue(GadgetMode.BUILDING.matches(stack) && !mobile.accessible(p), "building mode");
        GadgetNBT.setMode(stack, new com.direwolf20.buildinggadgets2.util.modes.Paste());
        h.assertTrue(GadgetMode.BLUEPRINTS.matches(stack) && mobile.accessible(p), "return to library");
        var normal = new ItemStack(Registration.CopyPaste_Gadget.get());
        h.assertTrue(
                GadgetNBT.getMode(normal).getId().getPath().equals("copy"), "old gadget affected");
        var energy = stack.getCapability(Capabilities.EnergyStorage.ITEM);
        int charged = energy.receiveEnergy(10000, false);
        var target = pos.offset(0, 1, 2);
        GadgetNBT.setAnchorPos(stack, target.below());
        gadget.use(level, p, InteractionHand.MAIN_HAND);
        h.assertTrue(energy.getEnergyStored() == charged, "missing blocks spent energy");
        p.getInventory().add(new ItemStack(Items.STONE));
        gadget.use(level, p, InteractionHand.MAIN_HAND);
        h.assertTrue(
                energy.getEnergyStored() == charged - gadget.getEnergyCost(),
                "energy cost "
                        + charged
                        + " -> "
                        + energy.getEnergyStored()
                        + " cost="
                        + gadget.getEnergyCost()
                        + " creative="
                        + p.isCreative()
                        + " inv="
                        + p.getInventory().countItem(Items.STONE)
                        + " anchor="
                        + GadgetNBT.getAnchorPos(stack)
                        + " target="
                        + level.getBlockState(target));
        h.runAfterDelay(
                35,
                () -> {
                    h.assertTrue(level.getBlockState(target).is(Blocks.STONE), "block not built");
                    h.assertTrue(p.getInventory().countItem(Items.STONE) == 0, "item cost");
                    gadget.undo(level, p, stack);
                    h.runAfterDelay(
                            35,
                            () -> {
                                h.assertTrue(level.getBlockState(target).isAir(), "undo");
                                p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                                h.assertTrue(!mobile.accessible(p), "stale access");
                                h.succeed();
                            });
                });
    }
}
