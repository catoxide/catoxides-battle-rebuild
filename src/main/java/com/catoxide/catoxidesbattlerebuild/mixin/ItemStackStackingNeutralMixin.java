package com.catoxide.catoxidesbattlerebuild.mixin;

import com.catoxide.catoxidesbattlerebuild.core.item.StackingNeutralComponents;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 堆叠合并谓词放行：{@code ItemStack#isSameItemSameComponents} 是「两堆能否合并」
 * 的唯一谓词（javap 实证 1.21.1：GUI 合并 AbstractContainerMenu 四处、掉落物合并
 * {@code ItemEntity#areMergable} 都汇聚到这里；原版 = 同物品 + 组件映射全等）。
 *
 * <p>原版全等判定失败时，若差异**只**由已登记的「堆叠中性组件」构成
 * （见 {@link StackingNeutralComponents}），放行合并——于是带来源标记的堆可以与
 * 无标记的同名堆合并（container-overhaul 2026-12-17「既要又要」）。标记的生死
 * 不在这里决定，仍由写入侧容器策略决定。
 *
 * <p>R1：只查询 + 委托；R3：注册表为空时行为与原版完全一致（快路径直接返回原结果）。
 */
@Mixin(ItemStack.class)
public abstract class ItemStackStackingNeutralMixin {

    @Inject(method = "isSameItemSameComponents", at = @At("RETURN"), cancellable = true)
    private static void catoxides$differOnlyByNeutral(ItemStack a, ItemStack b,
                                                      CallbackInfoReturnable<Boolean> cir) {
        if (!Boolean.FALSE.equals(cir.getReturnValue())) {
            return; // 原版判定已可合并（或空栈对）：不动
        }
        if (StackingNeutralComponents.isEmpty()) {
            return;
        }
        if (a.is(b.getItem()) && !a.isEmpty() && !b.isEmpty()
                && StackingNeutralComponents.differsOnlyByNeutral(a, b)) {
            cir.setReturnValue(Boolean.TRUE);
        }
    }
}