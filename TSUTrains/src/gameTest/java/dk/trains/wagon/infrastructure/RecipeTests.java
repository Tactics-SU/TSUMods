package dk.trains.wagon.infrastructure;

import com.mojang.authlib.GameProfile;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@GameTestHolder("tsutrains")
@PrefixGameTestTemplate(false)
public class RecipeTests {
    private static ResourceLocation id(String key) {
        return ResourceLocation.fromNamespaceAndPath("tsutrains", key);
    }

    private static void craft(GameTestHelper h, CraftingInput input, String path, Item expected) {
        var level = h.getLevel();
        var result = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level);
        if (expected == null) {
            h.assertTrue(result.isEmpty(), "Unexpected recipe " + result);
            return;
        }
        var recipe = result.orElseThrow(() -> new IllegalStateException("Missing craft " + path));
        var output = recipe.value().assemble(input, level.registryAccess());
        h.assertTrue(
                recipe.id().equals(id(path)) && output.is(expected) && output.getCount() == 1,
                "Wrong result for " + path + " from " + recipe.id());
        h.assertTrue(
                level.getServer().getAdvancements().get(id("recipes/" + path)) != null,
                "Missing unlock " + path);
    }

    private static void supply(Inventory inv, ItemStack stack, int count) {
        for (int i = 0; i < count; i += 32) {
            inv.add(stack.copyWithCount(Math.min(32, count - i)));
        }
    }

    @GameTest(template = "empty")
    public static void releasedCatalog(GameTestHelper h) {
        h.assertTrue(!BuiltInRegistries.BLOCK.containsKey(id("deck")), "legacy deck");
        for (var legacy : List.of("carriage", "integrated_carriage")) {
            h.assertTrue(!BuiltInRegistries.ITEM.containsKey(id(legacy)), "legacy " + legacy);
        }
        h.assertTrue(
                BuiltInRegistries.ITEM.stream().filter(i -> i instanceof WagonItem).count()
                        == Stock.values().length,
                "catalog size");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void goodsInventory(GameTestHelper h) {
        var a = h.makeMockPlayer(GameType.SURVIVAL);
        var b = h.makeMockPlayer(GameType.SURVIVAL);
        int quarter = TrainConfig.slots() / 4;
        var loads = new Goods.Load[4];
        for (int i = 0; i < 4; i++) {
            loads[i] = new Goods.Load(quarter, List.of(), 8);
        }
        var single =
                new GoodsMenu(3, a.getInventory(), new Goods.Load[] {loads[2]}, 2, 4, p -> true);
        h.assertTrue(
                single.section() == 0
                        && single.label(0).equals("3")
                        && single.totalSlots() == quarter,
                "mixed goods label");
        a.getInventory().setItem(9, new ItemStack(Items.DIAMOND, 64));
        single.quickMoveStack(a, single.totalSlots());
        h.assertTrue(loads[2].getStackInSlot(0).getCount() == 64, "mixed goods shift");
        loads[2].setStackInSlot(0, ItemStack.EMPTY);
        var left = new GoodsMenu(1, a.getInventory(), loads, 2, p -> true);
        var right = new GoodsMenu(2, b.getInventory(), loads, 2, p -> true);
        var click = ClickType.PICKUP;
        a.getInventory().setItem(9, new ItemStack(Items.DIAMOND, 64));
        left.quickMoveStack(a, left.totalSlots());
        h.assertTrue(
                loads[2].getStackInSlot(0).getCount() == 64 && loads[1].groups() == 0,
                "shift section");
        left.clicked(2 * quarter, 0, click, a);
        right.clicked(2 * quarter, 0, click, b);
        h.assertTrue(
                left.getCarried().getCount() == 64 && right.getCarried().isEmpty(),
                "concurrent goods");
        left.clicked(2 * quarter, 0, click, a);
        left.clickMenuButton(a, 1);
        left.clicked(2 * quarter, 0, click, a);
        h.assertTrue(left.getCarried().isEmpty(), "inactive section");
        h.assertTrue(!left.clickMenuButton(a, 4), "invalid section");
        left.clickMenuButton(a, 2);
        left.position(3 * quarter - 1, 10, 46);
        left.clicked(3 * quarter - 1, 0, click, a);
        h.assertTrue(
                left.getSlot(3 * quarter - 1).index == 3 * quarter - 1
                        && left.getSlot(3 * quarter - 1).isActive(),
                "last visible slot");
        for (int i = 0; i < quarter; i++) {
            var stack = new ItemStack(Items.DIAMOND, 64);
            if (i != 0) {
                h.assertTrue(loads[2].insertItem(i, stack, false).isEmpty(), "fill goods");
            }
            h.assertTrue(
                    loads[2].groups() == Math.ceilDiv((i + 1) * 8, quarter),
                    "group threshold " + i);
        }
        h.assertTrue(
                loads[2].insertItem(quarter - 1, new ItemStack(Items.DIAMOND), false).getCount()
                        == 1,
                "full section");
        for (int i = 0; i < quarter; i++) {
            loads[2].extractItem(i, 64, false);
        }
        h.assertTrue(loads[2].groups() == 0, "empty goods");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void sharedMenus(GameTestHelper h) {
        var a = h.makeMockPlayer(GameType.SURVIVAL);
        var b = h.makeMockPlayer(GameType.SURVIVAL);
        var load = new Bin.Load[] {new Bin.Load(Bin.TOTAL, new ItemStack(Items.DIAMOND), 65)};
        var left = new BinMenu(1, a.getInventory(), load, 0, p -> true);
        var right = new BinMenu(2, b.getInventory(), load, 0, p -> true);
        var click = ClickType.PICKUP;
        left.clicked(0, 0, click, a);
        right.clicked(0, 0, click, b);
        h.assertTrue(
                left.getCarried().getCount() == 64
                        && right.getCarried().getCount() == 1
                        && load[0].getStackInSlot(0).isEmpty(),
                "overlapping withdrawals");
        right.clicked(0, 0, click, b);
        left.clicked(0, 0, click, a);
        right.broadcastChanges();
        h.assertTrue(
                right.amount(0) == 65
                        && left.getCarried().isEmpty()
                        && right.getCarried().isEmpty(),
                "shared stock");
        var tank = new FluidTank(1024000);
        tank.fill(new FluidStack(Fluids.WATER, 1000), IFluidHandler.FluidAction.EXECUTE);
        var tanks = new IFluidHandler[] {tank};
        var first = new TankMenu(3, a.getInventory(), tanks, 0, p -> true);
        var second = new TankMenu(4, b.getInventory(), tanks, 0, p -> true);
        first.setCarried(new ItemStack(Items.BUCKET));
        second.setCarried(new ItemStack(Items.BUCKET));
        first.clicked(0, 0, click, a);
        second.clicked(0, 0, click, b);
        h.assertTrue(
                tank.isEmpty()
                        && first.getSlot(0).getItem().is(Items.WATER_BUCKET)
                        && second.getSlot(0).getItem().is(Items.BUCKET),
                "last bucket");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void workbench(GameTestHelper h) {
        var manager = h.getLevel().getRecipeManager();
        int base = 0;
        for (var holder : manager.getAllRecipesFor(RecipeType.CRAFTING)) {
            var key = holder.id();
            if (!key.getNamespace().equals("tsutrains")) {
                continue;
            }
            var input = new ArrayList<ItemStack>();
            for (var ingredient : holder.value().getIngredients()) {
                var options = ingredient.getItems();
                h.assertTrue(options.length > 0, "Empty ingredient " + key);
                input.add(options[0].copy());
            }
            while (input.size() < 9) {
                input.add(ItemStack.EMPTY);
            }
            var expected = BuiltInRegistries.ITEM.get(key);
            h.assertTrue(expected != Items.AIR, "Invalid result " + key);
            craft(h, CraftingInput.of(3, 3, input), key.getPath(), expected);
            base++;
        }
        h.assertTrue(
                base == 1
                        && manager.getAllRecipesFor(Assembly.TYPE.get()).size()
                                == Arrays.stream(Stock.values())
                                        .filter(Stock::available)
                                        .mapToInt(s -> s.cargo() ? 2 : 1)
                                        .sum(),
                "station only");
        var player =
                new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), "WorksQA")) {
                    @Override
                    public boolean hasDisconnected() {
                        return false;
                    }
                };
        player.setGameMode(GameType.SURVIVAL);
        var inv = player.getInventory();
        var pos = h.absolutePos(new BlockPos(1, 1, 1));
        var level = h.getLevel();
        var state = Works.BLOCK.get().defaultBlockState();
        player.setPos(pos.getX() + .5, pos.getY(), pos.getZ() - 2);
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        var hit = new BlockHitResult(Vec3.atBottomCenterOf(pos), Direction.UP, pos.below(), false);
        var hand = InteractionHand.MAIN_HAND;
        for (var facing : Direction.Plane.HORIZONTAL) {
            player.setYRot(facing.getOpposite().toYRot());
            var axis = facing.getClockWise();
            var bench = Works.ITEM.get().getDefaultInstance();
            player.setItemInHand(hand, bench);
            for (int offset : new int[] {-1, 1}) {
                var blocked = pos.relative(axis, offset);
                level.setBlockAndUpdate(blocked, Blocks.STONE.defaultBlockState());
                h.assertTrue(
                        !Works.ITEM
                                        .get()
                                        .place(new BlockPlaceContext(player, hand, bench, hit))
                                        .consumesAction()
                                && bench.getCount() == 1
                                && level.isEmptyBlock(pos)
                                && level.isEmptyBlock(pos.relative(axis, -offset))
                                && level.getBlockState(blocked).is(Blocks.STONE),
                        "blocked wing " + facing + offset);
                level.removeBlock(blocked, false);
            }
            for (int removed = -1; removed <= 1; removed++) {
                bench = Works.ITEM.get().getDefaultInstance();
                player.setItemInHand(hand, bench);
                h.assertTrue(
                        Works.ITEM
                                        .get()
                                        .place(new BlockPlaceContext(player, hand, bench, hit))
                                        .consumesAction()
                                && bench.isEmpty(),
                        "place center " + facing);
                for (int offset = -1; offset <= 1; offset++) {
                    var cell = pos.relative(axis, offset);
                    var part = level.getBlockState(cell);
                    h.assertTrue(
                            part.is(Works.BLOCK.get())
                                    && part.getValue(Works.FRONT) == facing
                                    && Works.center(cell, part).equals(pos),
                            "wrong anchor " + offset);
                }
                level.destroyBlock(pos.relative(axis, removed), true);
                for (int offset = -1; offset <= 1; offset++) {
                    h.assertTrue(level.isEmptyBlock(pos.relative(axis, offset)), "orphan wing");
                }
                var drops =
                        level.getEntitiesOfClass(
                                ItemEntity.class,
                                new AABB(pos).inflate(2),
                                e -> e.getItem().is(Works.ITEM.get()));
                h.assertTrue(
                        drops.size() == 1 && drops.getFirst().getItem().getCount() == 1,
                        "single bench drop");
                drops.getFirst().discard();
            }
        }
        level.setBlockAndUpdate(pos, state);
        Works.BLOCK
                .get()
                .setPlacedBy(level, pos, state, player, Works.ITEM.get().getDefaultInstance());
        player.setPos(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5);
        var display = (Works.Display) level.getBlockEntity(pos);
        h.assertTrue(display != null && display.sample().isEmpty(), "new station");
        var menu = new Works.Menu(1, inv, ContainerLevelAccess.create(level, pos));
        var other =
                new FakePlayer(level, new GameProfile(UUID.randomUUID(), "WorksQA2")) {
                    @Override
                    public boolean hasDisconnected() {
                        return false;
                    }
                };
        other.setGameMode(GameType.SURVIVAL);
        other.setPos(player.getX(), player.getY(), player.getZ() + 1);
        var second =
                new Works.Menu(2, other.getInventory(), ContainerLevelAccess.create(level, pos));
        h.assertTrue(menu.clickMenuButton(player, Works.Menu.MIX), "modular selector");
        h.assertTrue(!menu.clickMenuButton(player, Works.Menu.JOIN), "cannot join different cargo");
        h.assertTrue(
                !menu.straight()
                        && menu.clickMenuButton(player, Works.Menu.FLAT)
                        && menu.straight(),
                "straight selection");
        h.assertTrue(!second.clickMenuButton(other, Works.Menu.FLAT), "no straight diesel");
        var mixed = menu.cost();
        h.assertTrue(mixed.parts().size() <= 18, "merged materials " + mixed.parts().size());
        for (var part : mixed.parts()) {
            supply(inv, part.ingredient().getItems()[0], part.count());
        }
        h.assertTrue(menu.clickMenuButton(player, Works.Menu.BUILD) && inv.isEmpty(), "mixed bill");
        var modular = menu.getCarried();
        h.assertTrue(
                CargoEngine.straight(modular) && Sections.of(modular).code() == Sections.initial(),
                "default layout");
        var savedLayout = new Works.Display(pos, state);
        savedLayout.loadWithComponents(
                display.getUpdateTag(player.registryAccess()), player.registryAccess());
        savedLayout.sample().setCount(0);
        h.assertTrue(ItemStack.matches(modular, savedLayout.sample()), "mixed preview persistence");
        menu.setCarried(ItemStack.EMPTY);
        menu.getSlot(0).set(modular);
        h.assertTrue(
                !menu.cost().ready() && !menu.clickMenuButton(player, Stock.COACH.ordinal()),
                "no unchanged or passenger conversion");
        h.assertTrue(
                menu.clickMenuButton(player, Works.Menu.CHANGE) && menu.layout().kind(0) == 1,
                "edit existing layout");
        menu.getSlot(0).set(modular.copy());
        h.assertTrue(
                menu.straight()
                        && menu.clickMenuButton(player, Works.Menu.SLOPE)
                        && !CargoEngine.straight(menu.result())
                        && menu.cost().parts().isEmpty(),
                "change ends without extra materials");
        h.assertTrue(
                menu.clickMenuButton(player, Works.Menu.BUILD) && inv.isEmpty() && menu.fresh(),
                "apply ends");
        h.assertTrue(
                Sections.of(menu.getCarried()).code() == Sections.initial(), "preserve layout");
        menu.setCarried(ItemStack.EMPTY);
        menu.getSlot(0).set(Stock.GOODS.item.get().getDefaultInstance());
        h.assertTrue(
                menu.clickMenuButton(player, Stock.GOODS_QUAD.ordinal())
                        && menu.cost().parts().size() == 1
                        && menu.cost().parts().getFirst().count() == 3
                        && !menu.clickMenuButton(player, Works.Menu.BUILD),
                "pay only chain difference");
        inv.add(new ItemStack(Items.CHAIN, 3));
        h.assertTrue(menu.clickMenuButton(player, Works.Menu.BUILD) && inv.isEmpty(), "upgrade");
        menu.getSlot(0).set(menu.getCarried());
        menu.setCarried(ItemStack.EMPTY);
        menu.clickMenuButton(player, Stock.GOODS.ordinal());
        h.assertTrue(
                menu.cost().parts().isEmpty()
                        && menu.clickMenuButton(player, Works.Menu.BUILD)
                        && inv.isEmpty(),
                "no refund");
        menu.setCarried(ItemStack.EMPTY);
        menu.clickMenuButton(player, Works.Menu.MIX);
        h.assertTrue(
                menu.clickMenuButton(player, Works.Menu.SLOPE) && !menu.straight(),
                "restore slope");
        h.assertTrue(
                menu.clickMenuButton(player, Works.Menu.CHANGE)
                        && menu.clickMenuButton(player, Works.Menu.JOIN)
                        && menu.layout().at(0) == Stock.BOX_TWIN
                        && menu.layout().at(2) == Stock.GOODS_QUAD,
                "joined half");
        h.assertTrue(!menu.clickMenuButton(player, Works.Menu.JOIN + 2), "no cross join");
        h.assertTrue(
                menu.clickMenuButton(player, Works.Menu.CHANGE + 2)
                        && menu.clickMenuButton(player, Works.Menu.JOIN + 1)
                        && menu.layout().at(3)
                                == (Stock.BATTERY.available() ? Stock.BATTERY_TWIN : Stock.TWIN),
                "two independent halves");
        h.assertTrue(
                menu.clickMenuButton(player, Works.Menu.JOIN)
                        && !menu.layout().joined(0)
                        && menu.layout().joined(1),
                "split first half only");
        h.assertTrue(
                menu.clickMenuButton(player, Works.Menu.CHANGE + 3) && !menu.layout().joined(1),
                "editing a joined pair splits it");
        second.clickMenuButton(other, Stock.TWIN.ordinal());
        var secondCost = second.cost();
        for (var part : secondCost.parts()) {
            supply(other.getInventory(), part.ingredient().getItems()[0], part.count());
        }
        h.assertTrue(
                second.cost().ready() && !second.clickMenuButton(player, Works.Menu.BUILD),
                "foreign station menu");
        if (!Stock.BATTERY.available()) {
            h.assertTrue(
                    !menu.slots.getFirst().mayPlace(new Sections(Sections.DEFAULT).item()),
                    "reject unavailable FE layout");
            for (int i = 0; i < 4; i++) {
                for (int n = 0; n < 4; n++) {
                    menu.clickMenuButton(player, Works.Menu.CHANGE + i);
                    h.assertTrue(menu.layout().available(), "skip missing module");
                }
            }
        }
        if (!Works.Menu.hasMe()) {
            h.assertTrue(!menu.clickMenuButton(player, Works.Menu.ME), "no wireless without AE");
        }
        for (var stock : Stock.values()) {
            if (!stock.available()) {
                h.assertTrue(
                        !menu.clickMenuButton(player, stock.ordinal())
                                && manager.byKey(id(stock.id)).isEmpty()
                                && manager.byKey(id("straight/" + stock.id)).isEmpty(),
                        "disabled " + stock);
                continue;
            }
            inv.clearContent();
            craft(
                    h,
                    CraftingInput.of(
                            2,
                            1,
                            List.of(
                                    stock.item.get().getDefaultInstance(),
                                    new ItemStack(Items.RED_DYE))),
                    "",
                    null);
            menu.clickMenuButton(player, stock.ordinal());
            menu.clickMenuButton(player, Works.Menu.RESET);
            if (stock.cargo()) {
                h.assertTrue(
                        menu.clickMenuButton(player, Works.Menu.FLAT)
                                && CargoEngine.straight(menu.result())
                                && !menu.cost().parts().isEmpty(),
                        "straight recipe " + stock);
                menu.clickMenuButton(player, Works.Menu.SLOPE);
            }
            var cost = menu.cost();
            h.assertTrue(!cost.ready() && !cost.parts().isEmpty(), "empty build " + stock);
            var recipe = (Assembly) manager.byKey(id(stock.id)).orElseThrow().value();
            h.assertTrue(recipe.areas().size() == Livery.channels(stock), "paint channels");
            for (var part : cost.parts()) {
                var stack = part.ingredient().getItems()[0];
                h.assertTrue(
                        !BuiltInRegistries.ITEM
                                .getKey(stack.getItem())
                                .getNamespace()
                                .equals("tsutrains"),
                        "intermediate");
                supply(inv, stack, part.count());
            }
            var previous = display.sample();
            var last = inv.removeItem(0, 1);
            int before = inv.countItem(last.getItem());
            h.assertTrue(
                    !menu.clickMenuButton(player, Works.Menu.BUILD)
                            && inv.countItem(last.getItem()) == before,
                    "short bill");
            h.assertTrue(
                    ItemStack.matches(previous, display.sample()), "failed build changed model");
            inv.add(last);
            h.assertTrue(
                    menu.clickMenuButton(player, Works.Menu.BUILD)
                            && menu.getCarried().is(stock.item.get())
                            && inv.isEmpty()
                            && !menu.clickMenuButton(player, Works.Menu.BUILD),
                    "build " + stock);
            h.assertTrue(
                    ItemStack.matches(display.sample(), menu.getCarried()),
                    "wrong display " + stock);
            menu.setCarried(ItemStack.EMPTY);
        }
        h.assertTrue(
                second.selected() == Stock.TWIN
                        && second.clickMenuButton(other, Works.Menu.BUILD)
                        && second.getCarried().is(Stock.TWIN.item.get())
                        && other.getInventory().isEmpty()
                        && menu.getCarried().isEmpty()
                        && inv.isEmpty()
                        && ItemStack.matches(display.sample(), second.getCarried()),
                "independent station bills and shared display");
        second.setCarried(ItemStack.EMPTY);
        var original = Stock.COACH.item.get().getDefaultInstance();
        original.set(DataComponents.CUSTOM_NAME, Component.literal("QA"));
        menu.getSlot(0).set(original);
        h.assertTrue(
                !menu.clickMenuButton(player, Stock.TRAM.ordinal())
                        && !menu.clickMenuButton(player, 127),
                "bad id");
        menu.clickMenuButton(player, 32 + DyeColor.RED.getId());
        var stripe = menu.cost();
        var coach = (Assembly) manager.byKey(id(Stock.COACH.id)).orElseThrow().value();
        coach.result().setCount(0);
        h.assertTrue(coach.result().is(Stock.COACH.item.get()), "recipe snapshot leaked");
        h.assertTrue(
                stripe.parts().size() == 1
                        && stripe.parts().getFirst().count()
                                == Math.ceilDiv(coach.areas().get(1), TrainConfig.paintMicros()),
                "only stripe");
        for (int i = 0; i < 5; i++) {
            menu.clickMenuButton(player, 16 + i * 16 + DyeColor.RED.getId());
        }
        int need =
                (int)
                        Math.ceilDiv(
                                coach.areas().stream().mapToLong(Integer::longValue).sum(),
                                TrainConfig.paintMicros());
        h.assertTrue(
                menu.cost().parts().size() == 1 && menu.cost().parts().getFirst().count() == need,
                "round by colour");
        supply(inv, new ItemStack(Items.RED_DYE), need - 1);
        h.assertTrue(
                !menu.clickMenuButton(player, Works.Menu.BUILD)
                        && inv.countItem(Items.RED_DYE) == need - 1,
                "atomic cost");
        inv.add(new ItemStack(Items.RED_DYE));
        h.assertTrue(
                menu.clickMenuButton(player, Works.Menu.BUILD) && inv.isEmpty() && menu.fresh(),
                "repaint");
        var output = menu.getCarried();
        h.assertTrue(
                output.getHoverName().getString().equals("QA")
                        && Livery.of(output).equals(menu.paint()),
                "identity");
        var restored = new Works.Display(pos, state);
        restored.loadWithComponents(
                display.getUpdateTag(player.registryAccess()), player.registryAccess());
        h.assertTrue(
                restored.sample().is(Stock.COACH.item.get())
                        && Livery.of(restored.sample()).equals(menu.paint())
                        && !restored.sample().has(DataComponents.CUSTOM_NAME),
                "display persistence");
        var saved = output.save(player.registryAccess());
        h.assertTrue(
                ItemStack.isSameItemSameComponents(
                        output,
                        ItemStack.parseOptional(player.registryAccess(), (CompoundTag) saved)),
                "livery persistence");
        menu.setCarried(ItemStack.EMPTY);
        menu.getSlot(0).set(output);
        menu.removed(player);
        h.assertTrue(inv.countItem(Stock.COACH.item.get()) == 1, "returned on close");
        level.destroyBlock(pos.east(), false);
        h.assertTrue(
                !second.stillValid(other) && !second.clickMenuButton(other, Stock.COACH.ordinal()),
                "stale session");
        h.succeed();
    }
}
