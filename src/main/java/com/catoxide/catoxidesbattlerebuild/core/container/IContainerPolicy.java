package com.catoxide.catoxidesbattlerebuild.core.container;

import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/**
 * 容器策略：内容包对「能否往某个容器里放东西」的判定。
 *
 * <p>core 只在插入门槛（{@code Slot#mayPlace} 与 {@code Container#canPlaceItem}）处查询，
 * 不持有任何具体规则。空注册表 = 全部放行 = 原版行为（R3）。
 */
public interface IContainerPolicy {

    /**
     * @return {@code true} 表示这次插入必须被拒绝
     */
    default boolean blocksInsertion(Container container, int slot, ItemStack stack) {
        return false;
    }

    /**
     * 当 {@link #blocksInsertion} 已返回 {@code true} 时，这次插入是否仍然放行。
     *
     * <p>场景：排序 mod（IPN 等）会把物品从容器里移出去再放回来，而容器被策略
     * 锁成「只能拿出」。若被放入的 stack 本来就是从这类容器里出来的（由策略自己
     * 判定，例如带来源标记组件），策略可以放行；默认 {@code false} = 全拦。
     *
     * <p>只在 GUI 路径（{@code Slot#mayPlace}）被查询；自动化路径（漏斗/管道）
     * 不看本方法，保持全拦。
     */
    default boolean permitsBlockedInsertion(Container container, int slot, ItemStack stack) {
        return false;
    }

    /**
     * 通知钩子：随机战利品容器的内容刚被战利品表生成完毕
     * （{@code RandomizableContainerBlockEntity#unpackLootTable} 之后）。
     * 包可以在此给容器内物品打上来源标记等，之后这些物品被取出再放回时
     * 才能通过 {@link #permitsBlockedInsertion}。
     *
     * <p>注意 {@code unpackLootTable} 不只由「玩家打开」触发，任何读取容器的
     * 行为（如漏斗取物）都会触发，所以 core 在基类方法上挂钩而不是在交互事件里。
     */
    default void onLootGenerated(Container container) {
    }
}
