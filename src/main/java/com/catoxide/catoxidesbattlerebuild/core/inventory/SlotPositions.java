package com.catoxide.catoxidesbattlerebuild.core.inventory;

import com.catoxide.catoxidesbattlerebuild.mixin.SlotPositionAccess;
import net.minecraft.world.inventory.Slot;

/**
 * 槽位坐标的写入口（{@code Slot.x/y} 在 1.21.1 是 final）。
 *
 * <p>原版容器屏的 {@code findSlot}/{@code renderSlot} 每帧读 {@code slot.x/y}，所以「屏侧
 * 动态布局要挪槽」只能改这两个值。这里把 {@link SlotPositionAccess} 混入的细节留在 core，
 * 内容包只调本类，不直接引 mixin 类型。
 */
public final class SlotPositions {

    private SlotPositions() {
    }

    public static void move(Slot slot, int x, int y) {
        SlotPositionAccess access = (SlotPositionAccess) (Object) slot;
        access.catoxides$setX(x);
        access.catoxides$setY(y);
    }
}
