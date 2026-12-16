package com.catoxide.catoxidesbattlerebuild.core.contentpack;

import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 内容包 loot_table JSON 的物品存在性清洗（在 Minecraft 解析 loot table 之前）。
 *
 * <p>背景：1.21.1 的 loot table 用注册表 codec 解析物品 id，表里只要有一个不存在的物品
 * （例如 1214 里没有注册的 KubeJS 枪械蓝图物品、或 20260714 环境才有而 1214 没有的 mod 物品），
 * 整张表就会解析失败并被丢弃（日志 {@code Couldn't parse element ... loot_table}）。
 *
 * <p>做法：只清除「引用了未注册物品」的那部分掉落条目，表里其余内容照常保留；
 * 每个被清理的表用 ERROR 日志报告缺了哪些物品（日志是响亮的，但游戏不崩、不隔离包）。
 *
 * <p>覆盖的 JSON 形态（1.21.1 loot table / pool entry / loot function）：
 * <ul>
 *   <li>{@code pools[].entries[]} 里的 {@code minecraft:item}（{@code name} 字段）；</li>
 *   <li>组合条目（{@code group} / {@code alternatives} / {@code sequence} / {@code composite}）的 {@code children}；</li>
 *   <li>item 条目上的函数：{@code minecraft:set_item} 的 {@code item} 字段（缺失则取消整个条目）、
 *       函数里的 {@code entries} 列表（如 {@code set_contents}，缺失项逐个移除）；</li>
 *   <li>pool 级 {@code functions}。</li>
 * </ul>
 * 其他条目类型（{@code loot_table} 引用、{@code dynamic}、{@code tag}、未知类型）不改，
 * 交给 Minecraft 自己处理。
 */
public final class LootTableItemSanitizer {

    private static final String TAG = "ContentPackLoot";

    private LootTableItemSanitizer() {}

    /**
     * 清洗一个 loot table JSON 对象。就地修改 {@code root}。
     *
     * @return 是否有改动（有改动才需要重新序列化）
     */
    public static boolean sanitize(String packId, String tableId, JsonElement root) {
        if (root == null || !root.isJsonObject()) {
            return false;
        }
        JsonObject table = root.getAsJsonObject();
        JsonElement poolsEl = table.get("pools");
        if (poolsEl == null || !poolsEl.isJsonArray()) {
            return false;
        }
        Set<String> missing = new LinkedHashSet<>();
        boolean changed = false;
        JsonArray pools = poolsEl.getAsJsonArray();
        for (int i = pools.size() - 1; i >= 0; i--) {
            JsonElement pe = pools.get(i);
            if (!pe.isJsonObject()) {
                continue;
            }
            JsonObject pool = pe.getAsJsonObject();
            JsonElement entriesEl = pool.get("entries");
            if (entriesEl != null && entriesEl.isJsonArray()) {
                JsonArray entries = entriesEl.getAsJsonArray();
                if (sanitizeEntries(entries, missing)) {
                    changed = true;
                }
                if (entries.isEmpty()) {
                    pools.remove(i);
                    changed = true;
                    continue;
                }
            }
            JsonElement funcsEl = pool.get("functions");
            if (funcsEl != null && funcsEl.isJsonArray()) {
                if (!sanitizeFunctions(funcsEl.getAsJsonArray(), missing)) {
                    pools.remove(i);
                    changed = true;
                }
            }
        }
        if (!missing.isEmpty()) {
            List<String> list = new ArrayList<>(missing);
            String preview = String.join(", ", list.subList(0, Math.min(6, list.size())));
            if (list.size() > 6) {
                preview += ", ...(+" + (list.size() - 6) + ")";
            }
            LogManager.serverError(TAG,
                    "ContentPack '%s' loot table '%s': %d unregistered item(s) — cancelling those drops (%s)",
                    packId, tableId, list.size(), preview);
        }
        return changed;
    }

    /** @return 是否删除了条目 */
    private static boolean sanitizeEntries(JsonArray entries, Set<String> missing) {
        boolean changed = false;
        for (int i = entries.size() - 1; i >= 0; i--) {
            JsonElement el = entries.get(i);
            if (!el.isJsonObject()) {
                continue;
            }
            if (!sanitizeEntry(el.getAsJsonObject(), missing)) {
                entries.remove(i);
                changed = true;
            }
        }
        return changed;
    }

    /** @return false = 取消整个条目 */
    private static boolean sanitizeEntry(JsonObject entry, Set<String> missing) {
        String type = getString(entry, "type");
        if (type == null) {
            return true;
        }
        if ("minecraft:item".equals(type)) {
            String name = getString(entry, "name");
            if (name != null && !itemExists(name)) {
                missing.add(name);
                return false;
            }
            return sanitizeFunctionsIn(entry, missing);
        }
        if ("minecraft:group".equals(type) || "minecraft:alternatives".equals(type)
                || "minecraft:sequence".equals(type) || "minecraft:composite".equals(type)) {
            JsonElement ch = entry.get("children");
            if (ch != null && ch.isJsonArray()) {
                JsonArray children = ch.getAsJsonArray();
                sanitizeEntries(children, missing);
                if (children.isEmpty()) {
                    return false;
                }
            }
            return true;
        }
        return true;
    }

    private static boolean sanitizeFunctionsIn(JsonObject holder, Set<String> missing) {
        JsonElement fe = holder.get("functions");
        if (fe == null || !fe.isJsonArray()) {
            return true;
        }
        return sanitizeFunctions(fe.getAsJsonArray(), missing);
    }

    /** @return false = 持有者条目要整体取消（例如 set_item 指向不存在的物品） */
    private static boolean sanitizeFunctions(JsonArray functions, Set<String> missing) {
        for (int i = functions.size() - 1; i >= 0; i--) {
            JsonElement fe = functions.get(i);
            if (!fe.isJsonObject()) {
                continue;
            }
            JsonObject f = fe.getAsJsonObject();
            String fid = getString(f, "function");
            if (fid == null) {
                fid = getString(f, "type");
            }
            if ("minecraft:set_item".equals(fid)) {
                String item = getString(f, "item");
                if (item != null && !itemExists(item)) {
                    missing.add(item);
                    return false;
                }
            }
            JsonElement nested = f.get("entries");
            if (nested != null && nested.isJsonArray()) {
                JsonArray list = nested.getAsJsonArray();
                sanitizeEntries(list, missing);
                if (list.isEmpty()) {
                    // 例如 set_contents 的容器内容全部被取消：去掉该函数，避免留下空 entries
                    functions.remove(i);
                }
            }
        }
        return true;
    }

    private static String getString(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()
                ? e.getAsString() : null;
    }

    private static boolean itemExists(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl != null && BuiltInRegistries.ITEM.containsKey(rl);
    }
}
