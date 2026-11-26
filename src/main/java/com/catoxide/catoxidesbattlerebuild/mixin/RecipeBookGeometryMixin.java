package com.catoxide.catoxidesbattlerebuild.mixin;

import com.catoxide.catoxidesbattlerebuild.core.ui.IRecipeBookGeometry;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * 让内容包能把原版配方书摆到任意位置（{@link IRecipeBookGeometry}）。
 *
 * <p>{@code width}/{@code height} 在 {@code RecipeBookComponent} 里只参与两条定位公式
 * （{@code initVisuals} / {@code updateTabs} / {@code render} / {@code mouseClicked}），
 * 改这两个字段 = 整本书连同它自己的控件与命中区一起平移。方法体不含任何包类；
 * 组件没被使用时字段也就没人读。
 */
@Mixin(RecipeBookComponent.class)
public abstract class RecipeBookGeometryMixin implements IRecipeBookGeometry {

    @Shadow
    private int width;

    @Shadow
    private int height;

    @Override
    public void catoxides$setGeometry(int width, int height) {
        this.width = width;
        this.height = height;
    }
}
