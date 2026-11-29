package com.catoxide.catoxidesbattlerebuild.core.inventory;

import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.Collection;

/**
 * 物品安全返还：所有「退回给玩家」的路径都走这里。
 *
 * <p>背包放得下就放背包；放不下明确掉在脚下并留一条 WARN —— 不会凭空消失，也不会覆盖已有物品。
 * 锁住的行按 {@link PlayerInventoryRules} 计，副手只参与合并（与原版 {@code getFreeSlot} 一致）。
 */
public final class ItemReturns {

    private static final String TAG = "ItemReturns";

    private ItemReturns() {
    }

    public static void give(Player player, ItemStack stack) {
        if (stack.isEmpty() || player.level().isClientSide) {
            return;
        }
        if (canFit(player, stack)) {
            player.getInventory().placeItemBackInInventory(stack);
            return;
        }
        if (player.drop(stack, false) == null) {
            LogManager.serverError(TAG, "%s 的物品 %s ×%d 没能放进背包也没能掉出来（PlayerTossEvent 被取消？）",
                    player.getName().getString(), stack.getHoverName().getString(), stack.getCount());
            return;
        }
        LogManager.serverWarn(TAG, "%s 背包放不下，%s ×%d 掉在脚下",
                player.getName().getString(), stack.getHoverName().getString(), stack.getCount());
    }

    public static void giveAll(Player player, Collection<ItemStack> stacks) {
        for (ItemStack stack : stacks) {
            give(player, stack);
        }
    }

    /** 背包（含锁格规则）是否装得下整叠；只用于给「掉在脚下」留日志，不参与实际写入。 */
    public static boolean canFit(Player player, ItemStack stack) {
        if (stack.isEmpty()) {
            return true;
        }
        Inventory inventory = player.getInventory();
        int capacity = mergeRoom(inventory.getItem(PlayerInventoryLayout.OFFHAND_SLOT), stack);
        for (int slot = 0; slot < PlayerInventoryLayout.ITEM_SLOTS && capacity < stack.getCount(); slot++) {
            if (PlayerInventoryRules.isLocked(inventory, slot)) {
                continue;
            }
            capacity += roomIn(inventory.getItem(slot), stack);
        }
        return capacity >= stack.getCount();
    }

    /** 空格子能放一整叠；同类可叠加的格子按剩余空间算。 */
    private static int roomIn(ItemStack destination, ItemStack stack) {
        if (destination.isEmpty()) {
            return stack.getMaxStackSize();
        }
        if (!destination.isStackable() || !ItemStack.isSameItemSameComponents(destination, stack)) {
            return 0;
        }
        return Math.max(0, destination.getMaxStackSize() - destination.getCount());
    }

    private static int mergeRoom(ItemStack destination, ItemStack stack) {
        return destination.isEmpty() ? 0 : roomIn(destination, stack);
    }
}