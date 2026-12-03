package com.catoxide.catoxidesbattlerebuild.mixin;

import com.catoxide.catoxidesbattlerebuild.core.recipe.RecipeJsonRewrites;
import com.google.gson.JsonElement;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.Map;

/**
 * 配方 reload 的 JSON 改写闸门。
 *
 * <p>{@code RecipeManager.apply} 拿到「配方 id → 原始 JSON」的 map 后才逐条解析；
 * 在这里换掉 map，就能在 {@code Ingredient} 解析之前删配方 / 换原料。
 * 具体规则住 core 的 {@link RecipeJsonRewrites}（静态表）；没有包注册规则时原样返回。
 *
 * <p>这就是 KubeJS {@code ServerEvents.recipes} 的 remove / replaceInput 同一层机制，
 * 只是随包出厂、不依赖 KubeJS。
 */
@Mixin(RecipeManager.class)
public abstract class RecipeManagerMixin {

    @ModifyVariable(method = "apply", at = @At("HEAD"), argsOnly = true)
    private static Map<ResourceLocation, JsonElement> catoxides$rewriteRecipeJson(
            Map<ResourceLocation, JsonElement> recipes) {
        return RecipeJsonRewrites.rewrite(recipes);
    }
}
