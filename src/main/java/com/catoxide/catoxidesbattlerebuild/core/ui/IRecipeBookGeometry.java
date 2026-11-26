package com.catoxide.catoxidesbattlerebuild.core.ui;

/**
 * 原版配方书（{@code RecipeBookComponent}）的位置注入点。
 *
 * <p>组件把位置写死成「屏幕中心 ± 一半尺寸」的两条公式，宽度/高度只在这两条公式里出现；
 * 由 mixin 替换这两个字段就能把整本书（含搜索框、页、标签、点击区）挪到任意位置，
 * 不用改它内部任何一处算术。
 *
 * <p>只暴露几何，不暴露可见性：开合语义仍归原版。
 */
public interface IRecipeBookGeometry {

    /**
     * 把「组件以为的屏幕尺寸」设成能推出目标左上角的值。
     *
     * <p>公式（与原版 {@code RecipeBookComponent} 一致）：
     * {@code x = (width - 147) / 2 - xOffset}、{@code y = (height - 166) / 2}。
     * 反向解即 {@code width = 2 * (x + xOffset) + 147}、{@code height = 2 * y + 166}。
     */
    void catoxides$setGeometry(int width, int height);
}
