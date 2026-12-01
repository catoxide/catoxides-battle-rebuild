package com.catoxide.catoxidesbattlerebuild.mixin;

import com.catoxide.catoxidesbattlerebuild.core.durability.DurabilityCapabilities;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;

/**
 * 把「可变最大耐久」接到 {@code Item.getMaxDamage(ItemStack)} 上。
 *
 * <p>为什么光有 {@link ItemStackMixin} 不够（2026-11-30 定位）：
 * NeoForge 1.21.1 把 {@code ItemStack.getMaxDamage()} 改成
 * {@code this.getItem().getMaxDamage(this)}，而<b>耐久条本身不经过它</b>——
 * {@code Item.getBarWidth/getBarColor} 直接调 {@code this.getMaxDamage(stack)}
 * （{@code IItemExtension} 的默认实现，读 {@code MAX_DAMAGE} 组件）。
 * 旧 mixin 只注入 {@code ItemStack.getMaxDamage()}，于是条宽/条色永远按原版上限算：
 * 变量上限降到 100 时，已用 100 点，条宽仍按 1561 算 → 还是绿条。
 *
 * <p>这里给 {@code Item} 加一个同签名方法覆盖接口默认实现：带
 * {@code custom_max_durability} 组件就返回它，否则回落原版 {@code MAX_DAMAGE}。
 * 条宽、条色、tooltip、损坏判定以及所有 {@code item.getMaxDamage(stack)} 的调用点
 * 都由此统一。
 */
@Mixin(Item.class)
public abstract class ItemMaxDamageMixin {

    public int getMaxDamage(ItemStack stack) {
        Integer customMax = stack.get(DurabilityCapabilities.CUSTOM_MAX_DURABILITY.get());
        if (customMax != null && customMax > 0) {
            return customMax;
        }
        return stack.getOrDefault(DataComponents.MAX_DAMAGE, 0);
    }
}
