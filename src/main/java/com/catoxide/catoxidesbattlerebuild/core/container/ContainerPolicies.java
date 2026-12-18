package com.catoxide.catoxidesbattlerebuild.core.container;

import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 容器策略注册表（仿 {@code HurtInterceptors}：core 只做登记与遍历，规则住内容包）。
 *
 * <p>被两处 mixin 查询：{@code Slot#mayPlace}（GUI 点击/Shift 点击）与
 * {@code RandomizableContainerBlockEntity#canPlaceItem}（漏斗/管道等自动化）。
 * 两处都必须拦，因为原版 {@code Slot#mayPlace} 默认恒为 {@code true}，不看容器。
 *
 * <p>R3：注册表为空时所有查询返回 {@code false}，行为 = 原版。
 */
public final class ContainerPolicies {

    private static final String TAG = "ContainerPolicies";
    private static final List<IContainerPolicy> POLICIES = new CopyOnWriteArrayList<>();

    private ContainerPolicies() {}

    public static void register(IContainerPolicy policy) {
        POLICIES.add(policy);
        LogManager.serverInfo(TAG, "ContainerPolicy registered: {}", policy.getClass().getName());
    }

    public static boolean blocksInsertion(Container container, int slot, ItemStack stack) {
        if (container == null || POLICIES.isEmpty()) {
            return false;
        }
        for (IContainerPolicy policy : POLICIES) {
            if (policy.blocksInsertion(container, slot, stack)) {
                return true;
            }
        }
        return false;
    }

    /** 自动化插入（canPlaceItem 路径）门槛；R3：空注册表/空容器返回 {@code false}。 */
    public static boolean blocksAutomationInsertion(Container container, int slot, ItemStack stack) {
        if (container == null || POLICIES.isEmpty()) {
            return false;
        }
        for (IContainerPolicy policy : POLICIES) {
            if (policy.blocksAutomationInsertion(container, slot, stack)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 「插入被拦」的容器上，这次 GUI 移动是否放行——由各策略自己判定
     * （见 {@link IContainerPolicy#permitsBlockedInsertion}），core 只做遍历。
     *
     * <p>2026-12-15（v2，来源标记法）：替代早先的「同类物品豁免」。现在的语义是
     * 「没进过玩家物品栏的东西可以放回去，进过背包（或背包新拿）的东西放不进去」
     * ——策略在战利品生成/容器首次打开时给物品打来源标记，物品写进玩家物品栏时
     * 摘掉标记（{@link IContainerPolicy#onItemEnteredPlayerInventory}），这里只查
     * stack 是否带标记。排序 mod（Inventory Profiles Next）与战利品箱「只能拿出」
     * 的冲突由此解决，且没有「背包物品碰巧与箱内同类就放行」的灰色地带。
     *
     * <p>只对 GUI 路径（{@code Slot#mayPlace}）查询；自动化路径（{@code canPlaceItem}，
     * 漏斗/管道）保持全拦，语义见 {@code LootChests} 的类注释。
     * 空物品/空注册表返回 {@code false}（全拦 = 原语义）。
     */
    public static boolean permitsBlockedInsertion(Container container, int slot, ItemStack stack) {
        if (container == null || stack == null || stack.isEmpty() || POLICIES.isEmpty()) {
            return false;
        }
        for (IContainerPolicy policy : POLICIES) {
            if (policy.permitsBlockedInsertion(container, slot, stack)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 战利品生成完毕的通知（core 在 {@code unpackLootTable} 之后调用）：
     * 各策略给容器内物品打来源标记等后续处理。R3：无策略时无操作。
     */
    public static void notifyLootGenerated(Container container) {
        if (container == null || POLICIES.isEmpty()) {
            return;
        }
        for (IContainerPolicy policy : POLICIES) {
            policy.onLootGenerated(container);
        }
    }

    /**
     * 物品写进玩家物品栏的通知（core 在玩家 {@code Inventory#setItem} 上挂钩）。
     * R3：无策略时无操作。
     */
    public static void onItemEnteredPlayerInventory(int slot, ItemStack stack) {
        if (stack == null || stack.isEmpty() || POLICIES.isEmpty()) {
            return;
        }
        for (IContainerPolicy policy : POLICIES) {
            policy.onItemEnteredPlayerInventory(slot, stack);
        }
    }

    /**
     * 物品写进世界方块容器的通知（core 在 {@code BaseContainerBlockEntity#setItem}
     * 上挂钩）。哪些容器参与规则由策略自决（原版类白名单）；R3：无策略时无操作。
     */
    public static void onItemEnteredWorldContainer(Container container, int slot, ItemStack stack) {
        if (container == null || stack == null || stack.isEmpty() || POLICIES.isEmpty()) {
            return;
        }
        for (IContainerPolicy policy : POLICIES) {
            policy.onItemEnteredWorldContainer(container, slot, stack);
        }
    }
}
