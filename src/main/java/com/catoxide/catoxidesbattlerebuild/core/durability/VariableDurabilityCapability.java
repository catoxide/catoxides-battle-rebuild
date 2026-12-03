package com.catoxide.catoxidesbattlerebuild.core.durability;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;

/**
 * 可变耐久能力实现（DataComponent 存储）
 * <p>使用 {@code CUSTOM_MAX_DURABILITY} 数据组件持久化每物品栈的自定义最大耐久，
 * 无需自研 Capability 存储（NeoForge 1.21.1 原生数据组件）。
 */
public class VariableDurabilityCapability implements IVariableDurability {

    @Override
    public int getMaxDamage(ItemStack stack) {
        Integer customMax = stack.get(DurabilityCapabilities.CUSTOM_MAX_DURABILITY);
        if (customMax != null && customMax > 0) {
            return customMax;
        }
        // 兜底读 MAX_DAMAGE 组件（与 1.21.1 原版 ItemStack.getMaxDamage 等价）。
        // 旧写法 stack.getItem().getMaxDamage(stack) 依赖 NeoForge 的 IItemExtension 默认方法，
        // 在耐久项目 52e21ac 里已确认是历史地雷；这里跟它保持一致直接读组件。
        return stack.getOrDefault(DataComponents.MAX_DAMAGE, 0);
    }

    @Override
    public void setMaxDamage(ItemStack stack, int newMax) {
        stack.set(DurabilityCapabilities.CUSTOM_MAX_DURABILITY, Math.max(1, newMax));
    }
}
