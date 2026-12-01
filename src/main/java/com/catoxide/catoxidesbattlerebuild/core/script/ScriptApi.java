package com.catoxide.catoxidesbattlerebuild.core.script;

import com.catoxide.catoxidesbattlerebuild.core.recipe.RecipeJsonRewrites;
import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import net.minecraft.resources.ResourceLocation;

/**
 * 包脚本能看到的<b>全部</b>能力（白名单；脚本没有 Java/Packages/反射入口）。
 *
 * <p>JS 侧用法：
 * <pre>{@code
 * recipes.remove('minecraft:chest');
 * recipes.replaceInput('minecraft:chest', 'sagittarius:chest');
 * log('...');
 * }</pre>
 *
 * <p>当前只暴露配方 JSON 改写（{@link RecipeJsonRewrites}）；等运行时定下来后，
 * 若需要更多能力，按 {@code design/SCRIPTING_RUNTIME.md} 的流程加白名单。
 */
public final class ScriptApi {

    private final String packId;

    public ScriptApi(String packId) {
        this.packId = packId;
    }

    /** 脚本所属包 id（只读）。 */
    public String getPackId() {
        return packId;
    }

    /** 删除所有产出 {@code output} 的配方（任意 recipe type）。 */
    public void remove(String output) {
        RecipeJsonRewrites.removeOutput(id(output, "recipes.remove"));
    }

    /** 把所有配方里作为原料的 {@code from} 换成 {@code to}。 */
    public void replaceInput(String from, String to) {
        RecipeJsonRewrites.replaceIngredient(
                id(from, "recipes.replaceInput(from)"),
                id(to, "recipes.replaceInput(to)"));
    }

    /** 包内日志（走 LogManager，带包 id）。 */
    public void log(String message) {
        LogManager.serverInfo("PackScript/" + packId, "%s", message);
    }

    private static ResourceLocation id(String raw, String where) {
        if (raw == null) {
            throw new IllegalArgumentException(where + ": id is null");
        }
        ResourceLocation id = ResourceLocation.tryParse(raw);
        if (id == null) {
            throw new IllegalArgumentException(where + ": invalid resource location '" + raw + "'");
        }
        return id;
    }
}
