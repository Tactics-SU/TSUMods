package dk.blueprint;

import com.direwolf20.buildinggadgets2.util.GadgetNBT;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.io.IOException;
import java.util.UUID;

/** Состояние импорта одного сеанса. Подтверждение замены привязано к источнику и записи. */
final class BlueprintImport {

    private final Catalog catalog;
    private final TemplateInventory inventory;
    private final GadgetStorage storage;
    private final boolean handheld;
    private ShareCode pending;
    private String pendingId = "";
    private Conflict conflict;

    private record Conflict(String id, String parent, String source, String name) {
        boolean matches(CompoundTag row, String destination, String key) {
            return source.equals(key)
                    && parent.equals(destination)
                    && id.equals(row.getString("id"));
        }
    }

    BlueprintImport(
            Catalog catalog, TemplateInventory inventory, GadgetStorage storage, boolean handheld) {
        this.catalog = catalog;
        this.inventory = inventory;
        this.storage = storage;
        this.handheld = handheld;
    }

    // Клиент подтверждает только идентификатор ранее проверенного кода.
    boolean paste(ServerPlayer player, CompoundTag request, CompoundTag response) {
        try {
            pending = ShareCode.decode(request.getString("code"), player.level());
            pendingId = UUID.randomUUID().toString();
            response.putInt("request", request.getInt("request"));
            response.putString("pending", pendingId);
            response.putString("name", pending.name());
            response.put("data", pending.data());
            response.put("stock", inventory.stock(player, pending.data()));
            return true;
        } catch (IOException e) {
            response.putString("reason", e instanceof RailPlan.Unsupported ? "railVersion" : "badCode");
            return false;
        }
    }

    boolean load(
            ServerPlayer player,
            ItemStack template,
            String key,
            String parent,
            String operation,
            String requestedName,
            FilterRequest filter,
            CompoundTag response)
            throws IOException {
        if (!catalog.folder(parent)) return false;
        boolean pasted = pending != null && pendingId.equals(key);
        var data = pasted ? pending.data() : inventory.templateData(template);
        if (data == null) return false;
        if (RailPlan.incompatible(data)) {
            response.putString("reason", "railVersion");
            return false;
        }
        data = filter.apply(player, data);
        if (data == null) {
            response.putString("reason", "emptyFilter");
            return false;
        }
        String name = pasted ? pending.name() : GadgetNBT.getTemplateName(template).strip();
        boolean initial = operation.equals("load") || operation.equals("loadAs");
        if (!initial) {
            if (conflict == null) return false;
            name = conflict.name();
        } else if (operation.equals("loadAs")) name = requestedName;
        if (!Catalog.valid(name)) return false;
        var row = catalog.named(parent, name);
        if (initial) {
            conflict = null;
            if (row != null) {
                conflict = new Conflict(row.getString("id"), parent, key, name);
                response.putString("conflict", name);
                return true;
            }
        } else {
            if (row == null || !conflict.matches(row, parent, key)) return false;
            if (operation.equals("duplicate")) {
                String base = name.substring(0, Math.min(name.length(), 116));
                int n = 2;
                do {
                    name = base + " (" + (n++) + ")";
                } while (catalog.named(parent, name) != null);
                row = null;
            } else if (row.getBoolean("folder")) return false;
        }
        if (row == null) row = catalog.create(parent, name, false);
        if (row == null) return false;
        boolean legacySkipAir = template.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .copyTag().getBoolean("blueprint_skip_air");
        return store(row, data, parent, legacySkipAir, response);
    }

    boolean store(
            CompoundTag row,
            CompoundTag data,
            String parent,
            boolean legacySkipAir,
            CompoundTag response)
            throws IOException {
        var list = AreaMask.working(data);
        if (list.isEmpty()) return false;
        catalog.store(row, data);
        if (legacySkipAir) row.putBoolean("skipAir", true);
        else row.remove("skipAir");
        String imported = row.getString("id");
        catalog.rows.put(imported, row);
        storage.activate(row, list);
        response.putString("imported", imported);
        response.putString("parent", parent);
        if (handheld) {
            var navigation = new CompoundTag();
            navigation.putString("parent", parent);
            navigation.putString("anchor", imported);
            var result = new CompoundTag();
            catalog.page(navigation, result);
            response.putInt("page", result.getInt("page"));
        }
        return true;
    }
}
