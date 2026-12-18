package com.catoxide.catoxidesbattlerebuild.core.item;

import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 「堆叠中性」数据组件注册表：登记在这里的组件**不参与**「两堆物品能否合并」的
 * 相等判定——带不带它、它的值是否相同，都不阻止同名同组件的物品堆叠。
 *
 * <p>动机（2026-12-17，container-overhaul 的来源标记）：原版
 * {@code ItemStack#isSameItemSameComponents} 要求组件映射全等（javap 实证：
 * {@code Objects.equals(a.components, b.components)}），GUI 合并（AbstractContainerMenu
 * 四处调用）与掉落物合并（{@code ItemEntity#areMergable}）都汇聚到这一个谓词。
 * 战利品箱的标记组件若参与比较，「带标记的堆」与「不带标记的同名堆」就永远合不到
 * 一起；登记为中性后，标记堆可与无标记同名堆自由合并，而标记的生死仍由写入侧的
 * 容器策略决定（{@code IContainerPolicy#onItemEnteredPlayerInventory} /
 * {@code onItemEnteredWorldContainer}）——「既要又要」：拿在手上保标记 + 与无标记
 * 同名物品合并。
 *
 * <p>R1：mixin 只做查询 + 委托，「哪个组件是中性」由内容包登记（见
 * {@code LootChests#ensureStackingNeutral}）；R3：注册表为空时合并判定 = 原版行为。
 *
 * <p>性能：{@link #differsOnlyByNeutral} 只在原版全等判定已失败、且注册表非空时
 * 才被 mixin 调用（慢路径）；逐 key 比较，不分配映射副本（{@code DataComponentMap#filter}
 * 返回匿名视图、equals 不可靠，不用它）。
 */
public final class StackingNeutralComponents {

    private static final List<DataComponentType<?>> NEUTRAL = new CopyOnWriteArrayList<>();

    private StackingNeutralComponents() {}

    /** 登记一个堆叠中性组件；幂等（重复登记无副作用）。 */
    public static void register(DataComponentType<?> type) {
        if (type != null && !NEUTRAL.contains(type)) {
            NEUTRAL.add(type);
        }
    }

    public static boolean isEmpty() {
        return NEUTRAL.isEmpty();
    }

    /**
     * 两个 stack 是否「除中性组件外完全一致」。调用方保证：物品相同、双方非空、
     * 且原版全等判定已失败（本方法只处理「差集中性组件」这一种失败）。
     */
    public static boolean differsOnlyByNeutral(ItemStack a, ItemStack b) {
        if (NEUTRAL.isEmpty() || a.isEmpty() || b.isEmpty() || !a.is(b.getItem())) {
            return false;
        }
        DataComponentMap ca = a.getComponents();
        DataComponentMap cb = b.getComponents();
        Set<DataComponentType<?>> ka = ca.keySet();
        Set<DataComponentType<?>> kb = cb.keySet();
        // a 侧每个 key：值不同且非中性 → 不允许的差异
        for (DataComponentType<?> t : ka) {
            if (!Objects.equals(ca.get(t), cb.get(t)) && !NEUTRAL.contains(t)) {
                return false;
            }
        }
        // 只在 b 侧出现的 key：非中性 → 不允许的差异（a 侧 get 为 null）
        for (DataComponentType<?> t : kb) {
            if (!ka.contains(t) && !NEUTRAL.contains(t)) {
                return false;
            }
        }
        return true;
    }
}