package com.catoxide.catoxidesbattlerebuild.core.durability;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;

/**
 * 耐久降级 / 相同物品合并处理接口（主 mod 稳定抽象）。
 *
 * <p>mixin（主 mod 能力点）只做「判定 + 委派」，机制逻辑住 durability contentpack：
 * <ul>
 *   <li>经验修补 / 铁砧：修复完成后按配置降最大耐久；</li>
 *   <li>合成台「相同物品合并」：<b>取代原版 {@code RepairItemRecipe}</b> 的匹配与结果
 *       （原版只认 2 件、结果丢自定义组件且保留诅咒；这里按耐久项目的逻辑走）。</li>
 * </ul>
 * 无处理器时（插件未加载），mixin 直接放行（原版行为）。
 */
public interface IDurabilityDegradationHandler {

    /** 经验修补修复后处理（每修复 1 点按概率降 1 最大耐久）。 */
    void processMendingDegradation(ItemStack stack, ServerLevel level, int repairAmount);

    /** 铁砧修复后处理（按修复量比例降最大耐久）。 */
    void processAnvilDegradation(ItemStack result, ItemStack left, ServerLevel level);

    /**
     * 合成台「相同物品合并」是否匹配 —— 取代 {@code RepairItemRecipe.matches}。
     * 只有返回 true 的输入才会走 {@link #assembleCraftingMerge(CraftingInput)}。
     */
    boolean matchesCraftingMerge(CraftingInput input);

    /**
     * 合成台「相同物品合并」结果 —— 取代 {@code RepairItemRecipe.assemble}。
     * 不匹配 / 无法产出时返回 {@link ItemStack#EMPTY}。
     */
    ItemStack assembleCraftingMerge(CraftingInput input);
}
