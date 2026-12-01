package com.catoxide.catoxidesbattlerebuild.core.recipe;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 配方 JSON 的「加载前改写」表（core 层，静态注册表，与其它门一致）。
 *
 * <p>解决的问题：内容包想「让原版物品不可合成，并把所有配方里对它的引用换掉」。
 * 只覆盖几条原版 JSON 不够——模组配方也会引用同一个物品；而直接改 {@code Recipe} 对象又
 * 太晚（{@code Ingredient} 已经解析完）。所以本类在 {@code RecipeManager.apply} 解析之前
 * 改写原始 JSON map：
 * <ul>
 *   <li>{@link #removeOutput}：产出该物品的配方整条删掉（任意 recipe type）；</li>
 *   <li>{@link #replaceIngredient}：所有配方里以该物品为原料的引用换成另一个物品
 *       （字符串、{@code {"item": ...}}、数组里都处理；不碰 {@code result}/{@code results}）。</li>
 * </ul>
 *
 * <p>这和 KubeJS 的 {@code ServerEvents.recipes}（remove / replaceInput）是同一层机制，
 * 只是不依赖 KubeJS、随包出厂：{@code RecipeManagerMixin} 在 reload 时调用
 * {@link #rewrite(Map)}；表为空时原样返回（R3：包缺席不改原版行为）。
 *
 * <p>只处理 crafting 配方 JSON 里的物品 id；标签（{@code #...}）、战利品表、交易不在此列。
 */
public final class RecipeJsonRewrites {

    private static final Map<ResourceLocation, ResourceLocation> INPUT_REPLACEMENTS = new LinkedHashMap<>();
    private static final Set<ResourceLocation> REMOVED_OUTPUTS = new LinkedHashSet<>();

    private RecipeJsonRewrites() {
    }

    /** 把配方里作为原料的 {@code from} 换成 {@code to}。 */
    public static synchronized void replaceIngredient(ResourceLocation from, ResourceLocation to) {
        INPUT_REPLACEMENTS.put(from, to);
    }

    /** 产出 {@code output} 的配方整条删除。 */
    public static synchronized void removeOutput(ResourceLocation output) {
        REMOVED_OUTPUTS.add(output);
    }

    public static synchronized boolean active() {
        return !INPUT_REPLACEMENTS.isEmpty() || !REMOVED_OUTPUTS.isEmpty();
    }

    /**
     * 返回改写后的新 map（不改入参）；没有注册任何规则时原样返回。
     * 由 {@code RecipeManagerMixin} 在 {@code RecipeManager.apply} 的 HEAD 调用。
     */
    public static synchronized Map<ResourceLocation, JsonElement> rewrite(Map<ResourceLocation, JsonElement> recipes) {
        if (!active()) {
            return recipes;
        }
        Map<ResourceLocation, JsonElement> rewritten = new LinkedHashMap<>(recipes.size());
        for (Map.Entry<ResourceLocation, JsonElement> entry : recipes.entrySet()) {
            JsonElement json = entry.getValue();
            if (json == null || !json.isJsonObject()) {
                rewritten.put(entry.getKey(), json);
                continue;
            }
            if (producesRemovedOutput(json.getAsJsonObject())) {
                continue;
            }
            rewritten.put(entry.getKey(), rewriteIngredients(json.deepCopy()));
        }
        return rewritten;
    }

    // ============================================================
    // 删除：配方产出
    // ============================================================

    private static boolean producesRemovedOutput(JsonObject recipe) {
        if (matchesRemovedOutput(recipe.get("result"))) {
            return true;
        }
        JsonElement results = recipe.get("results");
        if (results != null && results.isJsonArray()) {
            for (JsonElement element : results.getAsJsonArray()) {
                if (matchesRemovedOutput(element)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean matchesRemovedOutput(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return false;
        }
        if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                if (matchesRemovedOutput(child)) {
                    return true;
                }
            }
            return false;
        }
        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            // 1.21 的 result 是 {"id": ...}；旧格式 / 部分模组用 {"item": ...}
            return matchesRemovedId(object.get("id")) || matchesRemovedId(object.get("item"));
        }
        return matchesRemovedId(element);
    }

    private static boolean matchesRemovedId(JsonElement element) {
        if (element == null || !element.isJsonPrimitive()) {
            return false;
        }
        JsonPrimitive primitive = element.getAsJsonPrimitive();
        if (!primitive.isString()) {
            return false;
        }
        ResourceLocation id = ResourceLocation.tryParse(primitive.getAsString());
        return id != null && REMOVED_OUTPUTS.contains(id);
    }

    // ============================================================
    // 替换：原料引用（跳过 result / results）
    // ============================================================

    private static JsonElement rewriteIngredients(JsonElement element) {
        if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            for (int i = 0; i < array.size(); i++) {
                array.set(i, rewriteIngredients(array.get(i)));
            }
            return array;
        }
        if (!element.isJsonObject()) {
            return element;
        }
        JsonObject object = element.getAsJsonObject();
        for (String key : new ArrayList<>(object.keySet())) {
            if ("result".equals(key) || "results".equals(key)) {
                continue; // 不碰产物
            }
            JsonElement value = object.get(key);
            if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                ResourceLocation replacement = INPUT_REPLACEMENTS.get(
                        ResourceLocation.tryParse(value.getAsString()));
                if (replacement != null) {
                    object.addProperty(key, replacement.toString());
                }
            } else {
                object.add(key, rewriteIngredients(value));
            }
        }
        return object;
    }
}
