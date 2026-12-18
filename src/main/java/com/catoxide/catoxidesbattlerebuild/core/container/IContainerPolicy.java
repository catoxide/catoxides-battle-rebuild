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
     * @return {@code true} 表示这次<b>手动</b>插入（GUI 路径，{@code Slot#mayPlace}）
     *         必须被拒绝；自动化路径（漏斗/管道）不看本方法，看
     *         {@link #blocksAutomationInsertion}
     */
    default boolean blocksInsertion(Container container, int slot, ItemStack stack) {
        return false;
    }

    /**
     * @return {@code true} 表示这次<b>自动化</b>插入（漏斗/分配器/能力包装经
     *         {@code Container#canPlaceItem}）必须被拒绝。与 {@link #blocksInsertion}
     *         分开：有的规则只锁手动（如 2026-12-17 的木桶锁——漏斗仍可往木桶里
     *         放，标记进木桶即被摘掉，洗不回来），有的规则两条路径都锁（战利品箱）。
     *         默认 {@code false} = 自动化不拦 = 原版行为（R3）。
     */
    default boolean blocksAutomationInsertion(Container container, int slot, ItemStack stack) {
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
     * （{@code RandomizableContainerBlockEntity#unpackLootTable} 真正走到
     * {@code LootTable#fill} 之后；空转读取不触发）。
     * 包可以在此给容器内物品打上来源标记等，之后这些物品被取出再放回时
     * 才能通过 {@link #permitsBlockedInsertion}。
     *
     * <p>注意 {@code unpackLootTable} 不只由「玩家打开」触发，任何读取容器的
     * 行为（如漏斗取物）都会调用它，所以 core 在基类方法上挂钩而不是在交互事件里。
     */
    default void onLootGenerated(Container container) {
    }

    /**
     * 通知钩子：有物品堆写进了玩家物品栏（玩家 {@code Inventory#setItem}——
     * 菜单点击/Shift/拖拽与拾取落地合并的最终写入口，护甲/副手槽也经过这里）。
     * 包可在此给 stack 摘掉「还属于战利品箱」之类的来源标记
     * （2026-12-17 语义：标记在物品进入玩家物品栏时消亡——
     * 没进过背包的物品可以在容器间搬来搬去/放回，进过背包的就永远放不回去了）。
     *
     * <p>只查询 + 委托（R1）：mixin 不碰任何包类，本方法就是 core↔包 的桥。
     */
    default void onItemEnteredPlayerInventory(int slot, ItemStack stack) {
    }

    /**
     * 通知钩子：有物品堆写进了世界方块容器（{@code BaseContainerBlockEntity#setItem}——
     * 箱子/木桶/潜影盒/漏斗/发射器等都继承的基类写入口；重写了 setItem 的类
     * 如漏斗不经过本钩子）。**哪些容器算「狭义容器」由包自己用原版类白名单判定**
     * （如 container-overhaul 只认箱子/木桶/潜影盒），mod 容器与自动化方块一律忽略——
     * 不需要、也不应该去猜 mod 的容器语义。
     *
     * <p>container-overhaul 的用法（2026-12-17）：写进「不是战利品箱的狭义容器」
     * 即摘掉来源标记，堵住「借道普通箱子把战利品洗回来」；白名单只有原版箱子 +
     * 木桶（用户定案），潜影盒/mod 容器/自动化方块不参与。光标/手上、战利品箱里、
     * 以及漏斗等中转容器里的标记不受影响。
     */
    default void onItemEnteredWorldContainer(Container container, int slot, ItemStack stack) {
    }
}
