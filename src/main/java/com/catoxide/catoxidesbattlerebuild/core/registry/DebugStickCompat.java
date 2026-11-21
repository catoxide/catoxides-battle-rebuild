package com.catoxide.catoxidesbattlerebuild.core.registry;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 调试棒兼容
 * <p>带自定义右键行为（调起界面等）的功能方块在 {@code RightClickBlock} 里接管/取消事件时，
 * 原版调试棒的 {@code useOn} 就轮不到，方块状态属性永远改不了。方块自己的右键处理
 * 在入口处用本类判断并提前返回，其余交互保持原样 —— 与方块是否为数据驱动无关。
 */
public final class DebugStickCompat {

    private DebugStickCompat() {
    }

    /** 玩家手持调试棒且有游戏管理员权限：这次右键属于原版调试棒（改方块状态），方块界面应让路。 */
    public static boolean isDebugSticking(Player player, ItemStack stack) {
        return player != null && stack.is(Items.DEBUG_STICK) && player.canUseGameMasterBlocks();
    }
}
