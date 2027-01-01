package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.containers.TemplateManagerContainer;
import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.setup.Registration;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.mojang.logging.LogUtils;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Серверный сеанс. Режимы BG2 0 и 1 относятся к менеджеру шаблонов, 2 и 3 — к гаджету в основной
 * или второй руке. Игрок не хранится внутри сеанса: ключи sessions должны освобождаться после
 * выхода из мира.
 */
public final class Library {
    private static final Map<ServerPlayer, Library> sessions = new WeakHashMap<>();
    private final UUID token = UUID.randomUUID();
    private final ItemStack tool, target;
    private final LibraryMode mode;
    private final int container;
    private final Catalog catalog;

    private final GadgetStorage storage;
    private final TemplateInventory inventory;
    private final BlueprintImport imports;
    private FolderCode folder;
    private StringBuilder upload;
    private int uploadId;
    private final MeSupply supply = new MeSupply();

    Library(ServerPlayer player, ItemStack stack, int modeId) {
        this.mode = LibraryMode.fromId(modeId);
        GadgetCopy.restore(stack);
        tool = stack;
        container = player.containerMenu.containerId;
        target =
                !mode.handheld()
                        ? player.containerMenu.getSlot(1).getItem().copy()
                        : ItemStack.EMPTY;
        catalog = Catalog.get(player.server, GadgetNBT.getUUID(stack));
        var worldData = BG2Data.get(player.server.overworld());
        storage = new GadgetStorage(tool, worldData);
        inventory = new TemplateInventory(tool, worldData, storage);
        imports = new BlueprintImport(catalog, inventory, storage, mode.handheld());
    }

    ListTag inventoryTemplates(ServerPlayer player) {
        return inventory.inventoryTemplates(player);
    }

    private ItemStack source(ServerPlayer player, String key) {
        if (mode == LibraryMode.READ_TEMPLATE) return target;
        if (!mode.handheld() || !accessible(player)) return ItemStack.EMPTY;
        return inventory.source(player, key);
    }

    static boolean active(ItemStack stack) {
        return GadgetCopy.direct(stack) || !GadgetStorage.selected(stack).isEmpty();
    }

    public static void open(ServerPlayer player, ItemStack stack, int modeId) {
        if (player.isSpectator()) return;
        var mode = LibraryMode.fromId(modeId);
        if (mode.handheld() && !GadgetMode.BLUEPRINTS.matches(stack)) return;
        if (!mode.handheld()) {
            var bottom = player.containerMenu.getSlot(1).getItem();
            if (bottom.getCount() != 1
                    || !(bottom.is(Registration.Template.get())
                            || mode == LibraryMode.WRITE_TEMPLATE && bottom.is(Items.PAPER))) {
                player.displayClientMessage(Component.translatable("bp.invalid"), true);
                return;
            }
        }
        var session = new Library(player, stack, modeId);
        sessions.put(player, session);
        session.changed(player);
        var response = new CompoundTag();
        response.putBoolean("open", true);
        if (mode.handheld() && net.neoforged.fml.ModList.get().isLoaded("ae2wtlib"))
            response.putBoolean("autoMe", GadgetStorage.autoMe(stack));
        response.putInt("mode", modeId);
        response.putUUID("library", GadgetNBT.getUUID(stack));
        response.putString("active", GadgetStorage.selected(stack));
        response.putString("source", GadgetNBT.getTemplateName(session.target));
        if (mode.handheld()) response.put("templates", session.inventoryTemplates(player));
        session.send(player, response);
    }

    private void changed(ServerPlayer player) {
        if (!mode.handheld())
            ((TemplateManagerContainer) player.containerMenu).getTe().setChanged();
        player.containerMenu.broadcastChanges();
    }

    boolean accessible(ServerPlayer player) {
        if (player.isSpectator()
                || !player.isAlive()
                || player.containerMenu.containerId != container) return false;
        if (mode.handheld())
            return GadgetMode.BLUEPRINTS.matches(tool) && player.containerMenu == player.inventoryMenu
                    && player.getItemInHand(mode.hand()) == tool;
        return player.containerMenu instanceof TemplateManagerContainer menu
                && menu.stillValid(player)
                && menu.getSlot(0).getItem() == tool
                && ItemStack.matches(target, menu.getSlot(1).getItem());
    }

    private void send(ServerPlayer player, CompoundTag data) {
        data.putUUID("token", token);
        PacketDistributor.sendToPlayer(player, new Blueprint.Response(data));
    }

    static void handle(ServerPlayer player, CompoundTag request) {
        String operation = request.getString("op");
        if (operation.equals(CatalogSync.OP)) {
            CatalogSync.accept(player, request);
            return;
        }
        if (operation.equals(TerrainFill.OP)) {
            TerrainFill.handle(player, request);
            return;
        }
        if (operation.equals("toggleModeMe")) {
            var tool = com.direwolf20.buildinggadgets2.common.items.BaseGadget.getGadget(player);
            if (player.containerMenu != player.inventoryMenu || !player.isAlive() || player.isSpectator()
                    || Construction.current(tool) == null || !MeSupply.available()) return;
            GadgetStorage.setAutoMe(tool, !GadgetStorage.autoMe(tool));
            player.containerMenu.broadcastChanges();
            return;
        }
        if (operation.equals(GadgetMode.OP)) {
            GadgetMode.handle(player, request);
            return;
        }
        if (operation.equals("axes")) {
            AxisLocks.update(player, request);
            return;
        }
        if (operation.equals("copyShape")) {
            var tool = com.direwolf20.buildinggadgets2.common.items.BaseGadget.getGadget(player);
            int shape = request.getInt("shape");
            if (player.containerMenu != player.inventoryMenu || !player.isAlive() || player.isSpectator()
                    || !GadgetMode.COPYING.matches(tool) || shape < -511 || shape > 511
                    || shape != 0 && shape % 2 == 0) return;
            GadgetCopy.setShape(tool, false, shape);
            player.containerMenu.broadcastChanges();
            return;
        }
        if (operation.equals("mirrorX") || operation.equals("mirrorZ")) {
            var tool = com.direwolf20.buildinggadgets2.common.items.BaseGadget.getGadget(player);
            if (player.containerMenu != player.inventoryMenu || !player.isAlive() || player.isSpectator()
                    || !GadgetMode.BLUEPRINTS.matches(tool) || !active(tool)) return;
            var data = BG2Data.get(player.server.overworld());
            var uuid = GadgetNBT.getUUID(tool);
            var cells = data.getCopyPasteList(uuid, false);
            if (cells == null || cells.isEmpty()) return;
            var mirror = operation.equals("mirrorX") ? BlueprintTransform.X : BlueprintTransform.Z;
            if (RailPlan.blocked(cells)) return;
            data.addToCopyPaste(uuid, mirror.apply(cells));
            GadgetNBT.setCopyUUID(tool);
            player.containerMenu.broadcastChanges();
            return;
        }
        if ((operation.equals("open") || operation.equals("next"))
                && !GadgetMode.BLUEPRINTS.matches(player.getMainHandItem())) return;
        if (operation.equals("next")
                && player.containerMenu == player.inventoryMenu
                && player.isAlive()
                && !player.isSpectator()
                && player.getMainHandItem().getItem() instanceof Blueprint.Gadget) {
            selectFavorite(player);
            return;
        }
        if (operation.equals("open")
                && player.getMainHandItem().getItem() instanceof Blueprint.Gadget
                && player.containerMenu == player.inventoryMenu) {
            open(player, player.getMainHandItem(), LibraryMode.MAIN_HAND.id);
            return;
        }
        Library session = sessions.get(player);
        if (session == null
                || !request.hasUUID("token")
                || !session.token.equals(request.getUUID("token"))) return;
        var response = new CompoundTag();
        try {
            if (!session.accessible(player) || operation.equals("close"))
                response.putBoolean("close", true);
            else if (operation.equals("folderPart") && session.appendPart(request)) return;
            else if (!session.apply(player, request, response, operation))
                response.putBoolean("error", true);
        } catch (IOException | RuntimeException e) {
            LogUtils.getLogger().warn("Blueprint operation failed", e);
            response.putBoolean("error", true);
        }
        if (session.mode.handheld() && !response.getBoolean("error")) {
            CatalogSync.changed(player);
        }
        if (operation.matches("[a-zA-Z]{1,32}")) {
            BlueprintLog.debug("operation={} error={} reason={} block={}", operation, response.getBoolean("error"),
                    response.getString("reason"), response.getString("failedBlock"));
        }
        if (response.getBoolean("close")) sessions.remove(player);
        session.send(player, response);
    }

    boolean appendPart(CompoundTag request) {
        if (!mode.handheld()) return false;
        int offset = request.getInt("offset"), id = request.getInt("request");
        String part = request.getString("code");
        if (offset == 0) {
            upload = new StringBuilder();
            uploadId = id;
        }
        if (upload == null || uploadId != id || upload.length() != offset
                || part.length() != FolderCode.PART || offset + part.length() >= FolderCode.MAX) {
            upload = null;
            return false;
        }
        upload.append(part);
        return true;
    }

    boolean apply(ServerPlayer player, CompoundTag request, CompoundTag response, String operation)
            throws IOException {
        String id = request.getString("id"),
                parent = request.getString("parent"),
                name = request.getString("name").strip();
        CompoundTag row = catalog.rows.get(id);
        boolean model = row != null && !row.getBoolean("folder");
        var filter = FilterRequest.read(request);
        if (filter == null) return false;
        CompoundTag chosen = null;
        if (FilterRequest.usesCatalogModel(operation)) {
            if (!model || mode == LibraryMode.READ_TEMPLATE) return false;
            var original = catalog.read(row);
            if (!GadgetStorage.validModel(original)) return false;
            if (RailPlan.incompatible(original)) {
                response.putString("reason", "railVersion");
                return false;
            }
            chosen = filter.apply(player, original);
            if (chosen == null) {
                response.putString("reason", "emptyFilter");
                return false;
            }
        }
        // Чтение и экспорт завершаются сразу. Для изменений каталога общий
        // хвост отмечает SavedData и обновляет открытое меню.
        switch (operation) {
            case "page" -> {
                catalog.page(request, response);
                return true;
            }
            case "shareFolder" -> {
                if (!mode.handheld() || row == null || model) return false;
                try {
                    String text = FolderCode.encode(catalog, row, player.level(), response);
                    response.putByteArray("folderCode", text.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                    return true;
                } catch (IOException e) {
                    response.putString("reason", "folderLimit");
                    return false;
                }
            }
            case "pasteFolder" -> {
                if (!mode.handheld()) return false;
                int offset = request.getInt("offset");
                var parts = upload;
                upload = null;
                folder = null;
                response.putInt("request", request.getInt("request"));
                String tail = request.getString("code");
                if (offset != 0 && (parts == null || parts.length() != offset || uploadId != request.getInt("request"))
                        || tail.length() > FolderCode.PART) return false;
                try {
                    folder = FolderCode.decode(offset == 0 ? tail : parts.append(tail).toString(), player.level(), response);
                    return true;
                } catch (IOException e) {
                    response.putString("reason", e instanceof RailPlan.Unsupported ? "railVersion" : "badCode");
                    return false;
                }
            }
            case "folderPreview", "saveFolder" -> {
                if (!mode.handheld() || folder == null || !request.hasUUID("ticket")
                        || !folder.ticket.equals(request.getUUID("ticket"))) return false;
                if (operation.equals("folderPreview")) {
                    int index = request.getInt("index");
                    var data = folder.preview(index);
                    if (data == null) return false;
                    response.putUUID("ticket", folder.ticket);
                    response.putInt("index", index);
                    response.put("data", data);
                    response.put("stock", inventory.stock(player, data));
                    return true;
                }
                if (!request.contains("selected", net.minecraft.nbt.Tag.TAG_INT_ARRAY)) return false;
                String root = folder.save(catalog, parent, request.getIntArray("selected"));
                folder = null;
                response.putString("savedFolder", root);
                return true;
            }
            case "share" -> {
                if (!mode.handheld() || !model) return false;
                return share(player, row, chosen, response);
            }
            case "paste" -> {
                if (!mode.handheld() || !imports.paste(player, request, response)) return false;
                supply.preview(player, response);
                return true;
            }
            case "autoMe" -> {
                if (!mode.handheld() || !accessible(player)
                        || !net.neoforged.fml.ModList.get().isLoaded("ae2wtlib")) return false;
                storage.setAutoMe(!GadgetStorage.autoMe(tool));
                response.putBoolean("autoMe", GadgetStorage.autoMe(tool));
                changed(player);
                return true;
            }
            case "me" -> {
                return accessible(player) && supply.request(player, inventory, request, response, filter);
            }
            case "preview", "templatePreview" -> {
                boolean inventory = operation.equals("templatePreview");
                return preview(player, response, id, row, inventory, model);
            }
            case "folder" -> {
                var folder = catalog.create(parent, name, true);
                if (folder == null) return false;
                catalog.rows.put(folder.getString("id"), folder);
            }
            case "star" -> {
                if (!model) return false;
                row.putBoolean("star", !row.getBoolean("star"));
            }
            case "rename" -> {
                if (row == null
                        || !Catalog.valid(name)
                        || catalog.named(row.getString("parent"), name) != null) return false;
                row.putString("name", name);
                if (GadgetStorage.selected(tool).equals(id)) GadgetNBT.setTemplateName(tool, name);
            }
            case "move" -> {
                if (row == null || !catalog.move(row, parent)) return false;
            }
            case "delete" -> {
                if (row == null
                        || catalog.rows.values().stream()
                                .anyMatch(r -> id.equals(r.getString("parent")))) return false;
                if (GadgetStorage.selected(tool).equals(id)) storage.clear();
                catalog.rows.remove(id);
            }
            case "load", "loadAs", "replace", "duplicate" -> {
                String key = mode == LibraryMode.READ_TEMPLATE ? "" : id;
                if (mode == LibraryMode.WRITE_TEMPLATE
                        || !imports.load(
                                player,
                                source(player, key),
                                key,
                                parent,
                                operation,
                                name,
                                filter,
                                response)) return false;
                if (response.contains("conflict")) return true;
                response.putBoolean("close", true);
            }
            case "export" -> {
                if (!mode.handheld() || !model || !accessible(player)) return false;
                return inventory.export(player, row, chosen, response);
            }
            case "variant", "overwrite" -> {
                if (!saveVersion(operation, row, name, chosen, filter, response)) return false;
                response.putBoolean("close", true);
            }
            case "select" -> {
                if (!select(player, row, chosen, filter)) return false;
                response.putBoolean("close", true);
            }
            default -> {
                return false;
            }
        }
        catalog.setDirty();
        changed(player);
        if (!response.getBoolean("close")) catalog.page(request, response);
        return true;
    }

    private boolean preview(
            ServerPlayer player,
            CompoundTag response,
            String id,
            CompoundTag row,
            boolean fromInventory,
            boolean model)
            throws IOException {
        if (fromInventory ? !mode.handheld() : !model) return false;
        var data = fromInventory ? inventory.templateData(source(player, id)) : catalog.read(row);
        if (fromInventory ? data == null : !GadgetStorage.validModel(data)) return false;
        if (RailPlan.incompatible(data)) {
            response.putString("reason", "railVersion");
            return false;
        }
        if (!fromInventory && GadgetStorage.selected(tool).equals(id)) {
            storage.previewFilter(response, data);
        }
        response.putBoolean("legacySkipAir", !fromInventory && row.getBoolean("skipAir"));
        response.putString("preview", id);
        response.put("data", data);
        response.put("stock", inventory.stock(player, data));
        supply.preview(player, response);
        return true;
    }

    private boolean share(
            ServerPlayer player, CompoundTag row, CompoundTag chosen, CompoundTag response) {
        try {
            if (chosen.contains(AreaMask.AIR) || chosen.contains(AreaMask.KEY) || chosen.contains(FillPlan.KEY))
                chosen = BG2Data.statePosListToNBTMapArray(AreaMask.working(chosen));
            var code = new ShareCode(row.getString("name"), chosen).exportCode(player.level());
            BlueprintLog.debug("export cells={} chars={} folder={}", chosen.getIntArray("statelist").length,
                    code.length(), code.startsWith(FolderCode.PREFIX));
            if (code.startsWith(FolderCode.PREFIX)) {
                response.putByteArray("folderCode", code.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            } else {
                response.putString("code", code);
            }
            response.putBoolean("localLoot", chosen.contains(LootCell.KEY));
            return true;
        } catch (ShareCode.UnsupportedBlock e) {
            response.putString("reason", "unsupportedBlock");
            response.putString("failedBlock", e.id);
            return false;
        } catch (IOException e) {
            response.putString("reason", "cannotShare");
            return false;
        }
    }

    private boolean select(
            ServerPlayer player, CompoundTag row, CompoundTag chosen, FilterRequest filter) {
        var list = AreaMask.working(chosen);
        if (list.isEmpty()) return false;
        if (mode == LibraryMode.WRITE_TEMPLATE) {
            var paper =
                    target.is(Items.PAPER)
                            ? new ItemStack(Registration.Template.get())
                            : target.copy();
            storage.write(paper, row, list, true);
            player.containerMenu.getSlot(1).set(paper);
        }
        storage.activate(row, list, filter.excluded(), filter.removed(), filter.pivot(), filter.transform().code(),
                filter.area(), filter.rule(), filter.fill(), filter.air());
        return true;
    }

    private boolean saveVersion(
            String operation,
            CompoundTag row,
            String name,
            CompoundTag chosen,
            FilterRequest filter,
            CompoundTag response)
            throws IOException {
        if (!mode.handheld() || filter.empty()) return false;
        boolean originalSkipAir = row.getBoolean("skipAir");
        String folder = row.getString("parent");
        if (operation.equals("variant")) {
            row = catalog.create(folder, name, false);
            if (row == null) {
                response.putString("reason", "variantName");
                return false;
            }
        }
        return imports.store(row, chosen, folder,
                originalSkipAir, response);
    }

    private static void selectFavorite(ServerPlayer player) {
        var library = new Library(player, player.getMainHandItem(), LibraryMode.MAIN_HAND.id);
        var stars =
                library.catalog.rows.values().stream().filter(r -> r.getBoolean("star")).toList();
        if (stars.isEmpty()) return;
        int index = stars.indexOf(library.catalog.rows.get(GadgetStorage.selected(library.tool)));
        var next = stars.get((index + 1) % stars.size());
        try {
            library.storage.activate(
                    next, AreaMask.working(library.catalog.read(next)));
            library.catalog.setDirty();
            CatalogSync.changed(player);
            library.changed(player);
            player.displayClientMessage(Component.literal(next.getString("name")), true);
        } catch (IOException | RuntimeException e) {
            LogUtils.getLogger().warn("Cannot select favorite", e);
        }
    }
}
