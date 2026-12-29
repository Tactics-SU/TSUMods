package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.BuildingUtils;
import com.direwolf20.buildinggadgets2.util.GadgetUtils;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.items.IItemHandler;

/** Запрос ограничен серверной моделью из окна или активной копией в гаджете.
 * Клиент передаёт только строку сметы и исключения, без ItemStack и количества. */
public final class MeSupply {
    // Не является допустимым идентификатором предмета. Пустой запрос не означает «всё».
    static final String ALL_MISSING = "*";
    private CompoundTag model;
    private int view;
    private long nextTick;

    static boolean available() {
        return ModList.get().isLoaded("ae2wtlib");
    }

    static boolean automatic(ItemStack tool) {
        if (tool == null || !(tool.getItem() instanceof Blueprint.Gadget) || !available()
                || !GadgetStorage.autoMe(tool)) return false;
        return switch (GadgetMode.of(tool)) {
            case BLUEPRINTS -> Library.active(tool);
            case BUILDING, EXCHANGING -> true;
            case COPYING, TERRAIN -> false;
        };
    }

    // BG2 checks once when scheduling, then checks again and pays in the server queue.
    // Only supplement a failed native lookup for one ordinary water source.
    public static boolean water(Player owner, ItemStack tool,
            net.neoforged.neoforge.fluids.FluidStack fluid, boolean simulate) {
        return tool != null && owner instanceof ServerPlayer player && !player.isCreative() && !player.isSpectator()
                && fluid.getFluid() == net.minecraft.world.level.material.Fluids.WATER
                && fluid.getAmount() == 1000 && automatic(tool)
                && Terminal.water(player, simulate);
    }

    public static void beforePlacement(Player owner, ItemStack tool, ArrayList<StatePos> cells,
            BlockPos origin, boolean replace, boolean exchanger) {
        if (!(owner instanceof ServerPlayer player) || player.isCreative() || player.isSpectator()
                || cells.isEmpty() || !automatic(tool)) return;
        supply(player, tool, cells, origin, replace, exchanger);
    }

    static void forTerrain(ServerPlayer player, ItemStack tool, ArrayList<StatePos> cells) {
        supply(player, tool, cells, BlockPos.ZERO, false, false);
    }

    private static void supply(ServerPlayer player, ItemStack tool, ArrayList<StatePos> cells,
            BlockPos origin, boolean replace, boolean exchanger) {
        // В BG2 вызов exchange для вставки и для Exchanging Gadget различается последним флагом.
        var mode = GadgetMode.of(tool);
        if (exchanger != (mode == GadgetMode.EXCHANGING) || replace && mode == GadgetMode.BUILDING) return;
        int budget = cells.size();
        if (mode != GadgetMode.BLUEPRINTS) {
            int cost = BuildingUtils.getEnergyCost(tool);
            if (cost > 0) budget = BuildingUtils.getEnergyStored(tool) / cost;
            if (budget <= 0) return;
        }
        var level = player.serverLevel();
        var pending = new ArrayList<StatePos>();
        var stock = new CompoundTag();
        var sharedTracks = new java.util.HashSet<BlockPos>();
        for (var cell : cells) {
            if (cell.state.isAir()) continue;
            var pos = origin.offset(cell.pos);
            if (!level.isInWorldBounds(pos) || !level.hasChunkAt(pos) || !level.mayInteract(player, pos)) continue;
            var current = level.getBlockState(pos);
            boolean empty = mode == GadgetMode.TERRAIN ? current.isAir() : current.canBeReplaced();
            if (replace ? current != cell.state : empty) {
                if (exchanger && !GadgetUtils.isValidBlockState(current, level, pos)) continue;
                pending.add(cell);
                if (pending.size() >= budget) break;
            } else if (cells instanceof RailPlan && current.is(cell.state.getBlock())
                    && Rails.track(cell.state)) {
                // Keep the joint for curve pricing, but credit the existing rail.
                pending.add(cell);
                var id = MaterialFilter.resource(cell.state, player).id();
                stock.putInt(id, stock.getInt(id) + 1);
                sharedTracks.add(cell.pos);
            }
        }
        if (cells instanceof RailPlan plan) {
            var needed = plan.arcs.stream().filter(arc -> !sharedTracks.contains(arc.a().pos())
                    || !sharedTracks.contains(arc.b().pos())
                    || RailPlacement.missing(level, origin.offset(arc.a().pos()), origin.offset(arc.b().pos()))).toList();
            if (pending.size() == sharedTracks.size() && needed.isEmpty()) return;
            pending = new RailPlan(pending, needed);
        } else if (pending.isEmpty()) return;
        var world = BG2Data.get(player.server.overworld());
        var inventory = new TemplateInventory(tool, world, new GadgetStorage(tool, world));
        var selection = new PreviewSelection(ignored -> {});
        selection.loadCells(pending, new CompoundTag(), player, false);
        var handler = inventory.boundHandler(player);
        var available = new CompoundTag();
        for (var item : selection.materials()) {
            if (item.stack().isEmpty()) continue;
            TemplateInventory.count(player, handler, available, item.stack());
            stock.putInt(item.id(), stock.getInt(item.id()) + available.getInt(item.id()));
        }
        selection.updateStock(stock);
        if (selection.materials().stream().noneMatch(item -> !item.stack().isEmpty() && selection.deficit(item) > 0)) return;
        if (!Terminal.present(player)) {
            player.displayClientMessage(Component.translatable("bp.meGone"), true);
            return;
        }
        var result = new CompoundTag();
        deliver(player, inventory, selection, ALL_MISSING, result);
        var message = Component.translatable("bp.got").append(" " + result.getInt("meDelivered")
                + "/" + result.getInt("meRequested"));
        if (!result.getString("meReason").isEmpty())
            message.append(" · ").append(Component.translatable("bp." + result.getString("meReason")));
        player.displayClientMessage(message, true);
    }

    void preview(ServerPlayer player, CompoundTag response) {
        model = null;
        if (!ModList.get().isLoaded("ae2wtlib") || !Terminal.present(player)) return;
        model = response.getCompound("data");
        response.putInt("meView", ++view);
    }

    boolean request(ServerPlayer player, TemplateInventory inventory, CompoundTag request,
            CompoundTag response, FilterRequest filter) {
        if (model == null || request.getInt("meView") != view || player.level().getGameTime() < nextTick)
            return false;
        if (filter.air() != null && filter.air().length() > model.getIntArray("statelist").length) return false;
        if (filter.fill() != null && !filter.fill().cells().isEmpty()
                && (filter.fill().cells().length() > model.getIntArray("statelist").length
                || !filter.fill().allowed(player.level()))) return false;
        nextTick = player.level().getGameTime() + 2;
        response.putInt("meResult", view);
        if (!Terminal.present(player)) {
            response.putString("notice", "meGone");
            model = null;
            return true;
        }
        var preview = new CompoundTag();
        preview.put("data", model);
        preview.putInt(BlueprintTransform.KEY, filter.transform().code());
        preview.put("excluded", MaterialFilter.encode(filter.excluded()));
        preview.putIntArray("removed", filter.removed());
        if (filter.air() != null) preview.putByteArray(AreaMask.AIR, filter.air().toByteArray());
        if (filter.area() != null) preview.putByteArray(AreaMask.KEY, filter.area().toByteArray());
        if (filter.fill() != null) filter.fill().write(preview);
        preview.put("stock", inventory.stock(player, model));
        var selection = new PreviewSelection(ignored -> {});
        selection.load(preview, player, true);
        if (!deliver(player, inventory, selection, request.getString("resource"), response)) return false;
        response.put("stock", inventory.stock(player, model));
        return true;
    }

    private static boolean deliver(ServerPlayer player, TemplateInventory inventory, PreviewSelection selection,
            String id, CompoundTag response) {
        boolean batch = ALL_MISSING.equals(id);
        var overflow = overflow(player, inventory);
        int requested = 0, delivered = 0;
        boolean matched = false;
        String reason = "";
        for (var item : selection.materials()) {
            if ((!batch && !item.id().equals(id)) || item.stack().isEmpty()) continue;
            matched = true;
            int missing = selection.deficit(item);
            if (missing == 0) continue;
            requested += missing;
            // После потери связи продолжаем только расчёт общего дефицита.
            if (reason.equals("mePower") || reason.equals("meOffline")) continue;
            var result = Terminal.pull(player, item.stack(), missing, overflow);
            delivered += missing - result.remaining();
            // Даже без пустых слотов следующий материал может дополнить неполную стопку.
            if (result.remaining() > 0) reason = result.reason();
        }
        if (!matched) return false;
        String notice = requested == 0 ? "meEnough" : delivered == requested ? "meDone"
                : delivered == 0 ? reason : "mePartial";
        response.putString("notice", notice);
        response.putString("meReason", reason);
        response.putInt("meRequested", requested);
        response.putInt("meDelivered", delivered);
        player.containerMenu.broadcastChanges();
        return true;
    }

    private static java.util.List<IItemHandler> overflow(ServerPlayer player, TemplateInventory inventory) {
        var targets = new java.util.ArrayList<IItemHandler>();
        addBackpack(targets, player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST));
        equippedBackpacks(player, targets);
        var bound = inventory.boundHandler(player);
        if (bound != null) targets.add(bound);
        return targets;
    }

    // Не заполняем произвольные сумки, инструменты и другие предметы с инвентарём.
    private static void addBackpack(java.util.List<IItemHandler> targets, ItemStack stack) {
        if (stack.isEmpty()) return;
        var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!id.getNamespace().equals("sophisticatedbackpacks") || !id.getPath().endsWith("backpack")) return;
        var slots = stack.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.ITEM);
        if (slots != null) targets.add(slots);
    }

    static void equippedBackpacks(ServerPlayer player, java.util.List<IItemHandler> targets) {
        if (ModList.get().isLoaded("curios")) Curios.addEquipped(player, targets);
    }

    private static final class Curios {
        static void addEquipped(ServerPlayer player, java.util.List<IItemHandler> targets) {
            top.theillusivec4.curios.api.CuriosApi.getCuriosInventory(player).ifPresent(curios -> {
                var slots = curios.getEquippedCurios();
                for (int i = 0; i < slots.getSlots(); i++) addBackpack(targets, slots.getStackInSlot(i));
            });
        }
    }

    // Never move items while planning. Check the linked terminal again at each refill.
    static int offered(ServerPlayer player, ItemStack tool, ItemStack item) {
        return automatic(tool) && Terminal.present(player) ? Terminal.offered(player, item) : 0;
    }

    static boolean refill(ServerPlayer player, ItemStack tool, ItemStack item, int amount) {
        if (amount <= 0 || !automatic(tool) || !Terminal.present(player)) return false;
        var world = BG2Data.get(player.server.overworld());
        var inventory = new TemplateInventory(tool, world, new GadgetStorage(tool, world));
        var result = Terminal.pull(player, item, amount, overflow(player, inventory));
        return result.remaining() < amount;
    }

    // Классы AE2 не загружаются в сборках без беспроводного терминала.
    private static final class Terminal {
        static boolean water(ServerPlayer player, boolean simulate) {
            var handler = de.mari_023.ae2wtlib.wct.CraftingTerminalHandler.getCraftingTerminalHandler(player);
            var terminal = handler.getCraftingTerminal();
            if (!enabled(terminal)) return false;
            if (terminal.getItem() instanceof appeng.api.implementations.items.IAEItemPowerStorage power
                    && power.getAECurrentPower(terminal) <= 0) return false;
            if (!handler.inRange()) return false;
            var grid = handler.getTargetGrid();
            if (grid == null || !grid.getEnergyService().isNetworkPowered()) return false;
            var key = appeng.api.stacks.AEFluidKey.of(net.minecraft.world.level.material.Fluids.WATER);
            var source = appeng.api.networking.security.IActionSource.ofPlayer(player);
            var storage = grid.getStorageService().getInventory();
            var energy = grid.getEnergyService();
            if (appeng.api.storage.StorageHelper.poweredExtraction(energy, storage, key, 1000, source,
                    appeng.api.config.Actionable.SIMULATE) != 1000) return false;
            if (simulate) return true;
            long taken = appeng.api.storage.StorageHelper.poweredExtraction(energy, storage, key, 1000, source);
            if (taken == 1000) return true;
            if (taken > 0) storage.insert(key, taken, appeng.api.config.Actionable.MODULATE, source);
            return false;
        }

        static boolean present(ServerPlayer player) {
            var handler = de.mari_023.ae2wtlib.wct.CraftingTerminalHandler.getCraftingTerminalHandler(player);
            return enabled(handler.getCraftingTerminal());
        }

        private static boolean enabled(ItemStack terminal) {
            return !terminal.isEmpty() && terminal.getOrDefault(
                    de.mari_023.ae2wtlib.api.AE2wtlibComponents.PICK_BLOCK, false);
        }

        private record Result(int remaining, String reason) {}

        static int offered(ServerPlayer player, ItemStack stack) {
            var handler = de.mari_023.ae2wtlib.wct.CraftingTerminalHandler.getCraftingTerminalHandler(player);
            var terminal = handler.getCraftingTerminal();
            if (!enabled(terminal) || !handler.inRange()) return 0;
            if (terminal.getItem() instanceof appeng.api.implementations.items.IAEItemPowerStorage power
                    && power.getAECurrentPower(terminal) <= 0) return 0;
            var grid = handler.getTargetGrid();
            if (grid == null || !grid.getEnergyService().isNetworkPowered()) return 0;
            return (int) grid.getStorageService().getInventory().extract(appeng.api.stacks.AEItemKey.of(stack),
                    100_000, appeng.api.config.Actionable.SIMULATE,
                    appeng.api.networking.security.IActionSource.ofPlayer(player));
        }

        static Result pull(ServerPlayer player, ItemStack stack, int missing, java.util.List<IItemHandler> overflow) {
            var handler = de.mari_023.ae2wtlib.wct.CraftingTerminalHandler.getCraftingTerminalHandler(player);
            var terminal = handler.getCraftingTerminal();
            if (terminal.getItem() instanceof appeng.api.implementations.items.IAEItemPowerStorage power
                    && !player.isCreative() && power.getAECurrentPower(terminal) <= 0) return new Result(missing, "mePower");
            if (!handler.inRange()) return new Result(missing, "meOffline");
            var grid = handler.getTargetGrid();
            if (grid == null || !grid.getEnergyService().isNetworkPowered()) return new Result(missing, "meOffline");
            var key = appeng.api.stacks.AEItemKey.of(stack);
            var source = appeng.api.networking.security.IActionSource.ofPlayer(player);
            var storage = grid.getStorageService().getInventory();
            var inv = player.getInventory();
            int left = missing;
            // Заполняем существующие стопки первыми. Никогда не меняем выбранный слот
            // и не извлекаем предметы без места, в том числе в творческом режиме.
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < inv.items.size(); i++) {
                    var current = inv.getItem(i);
                    if (current.isEmpty() != (pass == 1)) continue;
                    if (!current.isEmpty() && !ItemStack.isSameItemSameComponents(current, stack)) continue;
                    int room = Math.min(inv.getMaxStackSize(), stack.getMaxStackSize()) - current.getCount();
                    if (room <= 0) continue;
                    int amount = (int) appeng.api.storage.StorageHelper.poweredExtraction(
                            grid.getEnergyService(), storage, key, Math.min(left, room), source);
                    if (amount <= 0) return new Result(left, "meEmpty");
                    inv.setItem(i, stack.copyWithCount(current.getCount() + amount));
                    inv.setChanged();
                    left -= amount;
                    if (left == 0) return new Result(0, "");
                }
            }
            for (var target : overflow) {
                for (int slot = 0; slot < target.getSlots(); slot++) {
                    int offered = Math.min(left, target.getSlotLimit(slot));
                    if (offered <= 0) continue;
                    // Симуляция учитывает фильтры рюкзака, сторону контейнера и улучшения вместимости.
                    int room = offered - target.insertItem(slot, stack.copyWithCount(offered), true).getCount();
                    if (room <= 0) continue;
                    int amount = (int) appeng.api.storage.StorageHelper.poweredExtraction(
                            grid.getEnergyService(), storage, key, room, source);
                    if (amount <= 0) return new Result(left, "meEmpty");
                    var rejected = target.insertItem(slot, stack.copyWithCount(amount), false);
                    left -= amount - rejected.getCount();
                    if (!rejected.isEmpty()) {
                        // Если состояние изменилось после симуляции, возвращаем остаток в МЭ.
                        int returned = (int) storage.insert(key, rejected.getCount(),
                                appeng.api.config.Actionable.MODULATE, source);
                        rejected.shrink(returned);
                        if (!rejected.isEmpty()) player.drop(rejected, false);
                        return new Result(left, "meFull");
                    }
                    if (left == 0) return new Result(0, "");
                }
            }
            return new Result(left, "meFull");
        }
    }
}
