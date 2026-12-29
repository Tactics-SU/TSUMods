package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.setup.BG2DataComponents;
import com.direwolf20.buildinggadgets2.setup.Registration;
import com.direwolf20.buildinggadgets2.util.BuildingUtils;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;

import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import net.neoforged.neoforge.items.IItemHandler;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Снимок источников при открытии, повторная проверка слотов, экспорт и подсчёт запасов. */
final class TemplateInventory {

    private final ItemStack tool;
    private final BG2Data worldData;
    private final GadgetStorage storage;
    private final Map<String, ItemStack> templates = new LinkedHashMap<>();

    TemplateInventory(ItemStack tool, BG2Data worldData, GadgetStorage storage) {
        this.tool = tool;
        this.worldData = worldData;
        this.storage = storage;
    }

    private boolean importable(ItemStack stack) {
        if (stack.getCount() != 1 || stack == tool) return false;
        UUID id = stack.get(BG2DataComponents.GADGET_UUID);
        if (id == null || id.equals(tool.get(BG2DataComponents.GADGET_UUID))) return false;
        return stack.is(Registration.Template.get())
                || stack.is(Registration.CopyPaste_Gadget.get())
                || stack.getItem() instanceof Blueprint.Gadget && Library.active(stack);
    }

    // Источник определяем по слоту и снимку предмета. UUID модели от клиента не принимаем.
    ListTag inventoryTemplates(ServerPlayer player) {
        ListTag available = new ListTag();
        templates.clear();
        var copy = GadgetCopy.buffer(tool);
        var cells = worldData.getCopyPasteList(GadgetNBT.getUUID(copy), false);
        if (cells != null && !cells.isEmpty()) {
            templates.put(GadgetCopy.SOURCE, copy);
            var entry = new CompoundTag();
            entry.putString("id", GadgetCopy.SOURCE);
            entry.putString("device", GadgetCopy.SOURCE);
            available.add(entry);
        }
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            if (slot >= inventory.items.size() && slot != Inventory.SLOT_OFFHAND) continue;
            var stack = inventory.getItem(slot);
            if (!importable(stack)) continue;
            UUID uuid = stack.get(BG2DataComponents.GADGET_UUID);

            var blocks = worldData.getCopyPasteList(uuid, false);
            if (blocks == null || blocks.isEmpty()) continue;
            var entry = new CompoundTag();
            String key = Integer.toString(slot);
            templates.put(key, stack.copy());
            entry.putString("id", key);
            entry.putInt("slot", slot);
            if (!stack.is(Registration.Template.get()))
                entry.putString(
                        "device",
                        stack.is(Registration.CopyPaste_Gadget.get()) ? "copy" : "blueprint");
            entry.putString("name", GadgetNBT.getTemplateName(stack).strip());
            available.add(entry);
        }
        return available;
    }

    ItemStack source(ServerPlayer player, String key) {
        if (!templates.containsKey(key)) return ItemStack.EMPTY;
        if (GadgetCopy.SOURCE.equals(key)) return templates.get(key);
        var stack = player.getInventory().getItem(Integer.parseInt(key));
        return ItemStack.matches(templates.get(key), stack) ? stack : ItemStack.EMPTY;
    }

    CompoundTag templateData(ItemStack stack) {
        if (!importable(stack)) return null;
        UUID uuid = stack.get(BG2DataComponents.GADGET_UUID);
        if (uuid == null) return null;
        return model(worldData, uuid, stack == templates.get(GadgetCopy.SOURCE) ? GadgetCopy.shape(tool, true) : 0);
    }

    static CompoundTag model(BG2Data worldData, UUID uuid, int shape) {
        var data = worldData.getCopyPasteListAsNBTMap(uuid, false);
        if (!GadgetStorage.validModel(data)) return null;
        FillPlan.importMarkers(data);
        if (shape != 0) {
            var mask = AreaMask.of(data).diagonal(shape < 0, Math.abs(shape));
            data.putByteArray(AreaMask.KEY, mask.toByteArray());
        }
        return data;
    }

    boolean export(ServerPlayer player, CompoundTag row, CompoundTag data, CompoundTag response) {
        var inv = player.getInventory();
        int paper = -1, space = inv.getFreeSlot();
        if (!player.isCreative()) {
            for (int i = 0; i < inv.getContainerSize(); i++) {
                if (i >= inv.items.size() && i != Inventory.SLOT_OFFHAND) continue;
                var item = inv.getItem(i);
                if (!ItemStack.isSameItemSameComponents(item, Items.PAPER.getDefaultInstance()))
                    continue;
                paper = i;
                if (item.getCount() == 1) {
                    space = i;
                    break;
                }
            }
            if (paper < 0) {
                response.putString("reason", "noPaper");
                return false;
            }
        }
        if (space < 0) {
            response.putString("reason", "noSpace");
            return false;
        }
        var blocks = AreaMask.working(data);
        if (blocks.isEmpty() || RailPlan.blocked(blocks)) return false;
        var template = new ItemStack(Registration.Template.get());
        storage.write(template, row, blocks, true);
        // Стопка из одного листа освобождает слот для готового шаблона.
        // Списываем бумагу только после успешной записи данных в BG2.
        if (paper >= 0 && paper != space) inv.getItem(paper).shrink(1);
        inv.setItem(space, template);
        inv.setChanged();
        player.containerMenu.broadcastChanges();
        response.putString("exported", row.getString("name"));
        response.putBoolean("close", true);
        return true;
    }

    IItemHandler boundHandler(ServerPlayer player) {
        var bound = GadgetNBT.getBoundPos(tool);
        int side = GadgetNBT.getToolValue(tool, GadgetNBT.IntSettings.BIND_DIRECTION.getName());
        return bound == null
                        ? null
                        : BuildingUtils.getHandlerFromBound(
                                player, bound, side < 0 ? null : Direction.from3DDataValue(side));
    }

    CompoundTag stock(ServerPlayer player, CompoundTag data) {
        var counts = new CompoundTag();
        var handler = boundHandler(player);
        if (data.contains(LootCell.KEY)) {
            count(player, handler, counts, Items.ITEM_FRAME.getDefaultInstance());
            count(player, handler, counts, Items.GLOW_ITEM_FRAME.getDefaultInstance());
        }
        var states = StatePos.getBlockStateMapFromNBT(data.getList("blockstatemap", Tag.TAG_COMPOUND));
        var fill = FillPlan.read(data);
        for (var block : fill.materials()) states.add(block.defaultBlockState());
        if (data.contains(RailPlan.KEY)
                && BG2Data.statePosListFromNBTMapArray(data) instanceof RailPlan plan && !RailPlan.blocked(plan))
            new RailPreview(plan).costs((state, amount) -> states.add(state));
        if (data.contains(DecorData.KEY)) {
            var finishes = new java.util.HashSet<net.minecraft.world.level.block.state.BlockState>();
            for (var cell : BG2Data.statePosListFromNBTMapArray(data))
                if (cell instanceof DecorCell decor) {
                    if (!decor.parts.isEmpty()) count(player, handler, counts, DomumDecor.stack(decor));
                    else decor.materials(finishes::add);
                    decor.signItems(item -> count(player, handler, counts, new ItemStack(item)));
                }
            states.addAll(finishes);
        }
        for (var state : states) {
            if (state.isAir()) continue;
            var stack = MaterialFilter.resource(state, player).stack();
            if (stack.isEmpty()) continue;
            count(player, handler, counts, stack);
        }
        return counts;
    }

    static void count(ServerPlayer player, IItemHandler handler,
            CompoundTag counts, ItemStack stack) {
        String key = DecorCell.domumItem(stack) ? DomumDecor.id(stack) : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        if (counts.contains(key)) return;
        counts.putInt(key, available(player, handler, stack));
    }

    static int available(ServerPlayer player, IItemHandler handler, ItemStack stack) {
        int count = BuildingUtils.countItemStacks(player, stack);
        if (handler != null)
            for (int i = 0; i < handler.getSlots(); i++) {
                var slot = handler.getStackInSlot(i);
                if (ItemStack.isSameItem(slot, stack) && DecorCell.sameFinish(slot, stack)) count += slot.getCount();
            }
        return count;
    }
}
