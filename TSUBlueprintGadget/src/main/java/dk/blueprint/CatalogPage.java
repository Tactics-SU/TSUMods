package dk.blueprint;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Проекция каталога для клиента. Поиск и избранное используют плоский список, дерево раскрывает
 * путь к текущей папке.
 */
final class CatalogPage {

    private static final int PAGE = Catalog.PAGE;
    private final Catalog catalog;
    private final Map<String, CompoundTag> rows;

    CatalogPage(Catalog catalog) {
        this.catalog = catalog;
        this.rows = catalog.rows;
    }

    private static final Comparator<CompoundTag> ORDER =
            Comparator.comparing((CompoundTag r) -> !r.getBoolean("folder"))
                    .thenComparing(r -> r.getString("name"), String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(r -> r.getString("id"));

    private static CompoundTag brief(CompoundTag row, Map<String, Integer> levels) {
        var item = row.copy();
        item.remove("blob");
        item.putInt("depth", levels.getOrDefault(row.getString("parent"), 0));
        item.putBoolean("open", levels.containsKey(row.getString("id")));
        return item;
    }

    void page(CompoundTag request, CompoundTag response) {
        String parent = request.getString("parent");
        if (!catalog.folder(parent)) parent = "";
        String query = request.getString("q").toLowerCase(Locale.ROOT);
        int filter = request.getInt("filter");
        List<CompoundTag> matches = new ArrayList<>();
        Map<String, Integer> levels = new HashMap<>();
        if (filter == 0 && query.isEmpty()) {
            expand(parent, levels, matches);
        } else {
            search(parent, query, filter, matches);
        }
        int page = Math.clamp(request.getInt("page"), 0, Math.max(0, (matches.size() - 1) / PAGE));
        var anchor = rows.get(request.getString("anchor"));
        if (anchor != null) {
            int index = matches.indexOf(anchor);
            if (index >= 0) {
                page = index / PAGE;
                response.putString("anchor", request.getString("anchor"));
            }
        }
        ListTag list = new ListTag();
        int start = page * PAGE;
        // Если страница начинается внутри ветки, повторяем цепочку родительских папок.
        if (start > 0 && !levels.isEmpty()) {
            String id = matches.get(start).getString("parent");
            while (!id.isEmpty() && list.size() < PAGE) {
                var row = rows.get(id);
                list.add(0, brief(row, levels));
                id = row.getString("parent");
            }
        }
        for (int i = start; i < Math.min(matches.size(), start + PAGE); i++)
            list.add(brief(matches.get(i), levels));
        response.put("rows", list);
        response.putInt("page", page);
        response.putInt("total", matches.size());
        response.putString("parent", parent);
        if (!parent.isEmpty()) {
            response.putString("up", rows.get(parent).getString("parent"));
            response.putString("title", rows.get(parent).getString("name"));
        }
    }

    private void expand(String parent, Map<String, Integer> levels, List<CompoundTag> matches) {
        // Итеративно раскрываем только путь к выбранной папке.
        var path = new ArrayList<String>();
        for (String id = parent; !id.isEmpty(); id = rows.get(id).getString("parent")) path.add(id);
        Collections.reverse(path);
        levels.put("", 0);
        for (String id : path) levels.put(id, levels.size());
        var children = new HashMap<String, List<CompoundTag>>();
        for (var row : rows.values()) {
            String owner = row.getString("parent");
            if (levels.containsKey(owner))
                children.computeIfAbsent(owner, k -> new ArrayList<>()).add(row);
        }
        children.values().forEach(group -> group.sort(ORDER));
        var pending = new ArrayDeque<CompoundTag>();
        pending.addAll(children.getOrDefault("", List.of()));
        while (!pending.isEmpty()) {
            var row = pending.removeFirst();
            matches.add(row);
            var nested = children.get(row.getString("id"));
            if (nested != null) for (var child : nested.reversed()) pending.addFirst(child);
        }
    }

    private void search(String parent, String query, int filter, List<CompoundTag> matches) {
        for (var row : rows.values()) {
            boolean include =
                    switch (filter) {
                        case 1 -> row.getBoolean("star");
                        case 2 -> row.contains("used");
                        default -> row.getString("parent").equals(parent);
                    };
            if (include && row.getString("name").toLowerCase(Locale.ROOT).contains(query))
                matches.add(row);
        }
        if (filter == 2)
            matches.sort(Comparator.comparingLong((CompoundTag r) -> r.getLong("used")).reversed());
        else matches.sort(ORDER);
    }
}
