package example.contentpack.containeroverhaul.client;

import com.catoxide.catoxidesbattlerebuild.core.ui.SlotBookings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.neoforged.neoforge.client.event.ContainerScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * 创造模式物品栏「物品栏页」里的附属槽清理。
 *
 * <p>创造屏的 {@code ItemPickerMenu} 在物品栏页把玩家 {@code inventoryMenu} 的每个槽位各包一层
 * {@code SlotWrapper} 重排（其它页固定 45 格 + 快捷栏 9 格）。它的位置表只认识原版 46 个槽位：
 * 第 46 个之后一律落到 y=112 这一行，正好压在快捷栏/销毁格上。本包往 {@code inventoryMenu}
 * 追加了 9 个背包格 + 4 个升级格，于是它们在物品栏页里重复绘制。
 *
 * <p>修法：只在该页形状存在时，把附属槽对应的包装从 <b>客户端</b>
 * {@code ItemPickerMenu#slots} 摘掉。这个菜单是纯客户端（{@code super(null, 0)}，无同步器），
 * 服务端、真实 {@code inventoryMenu} 与 {@link SlotBookings} 登记都不动；切到别的页时原版用
 * {@code originalSlots} 整体还原，再切回来重新包装，所以这里每次渲染前按当前形状重做一遍。
 *
 * <p>钩子用 {@code ContainerScreenEvent.Render.Background}：它在原版槽位循环之前、
 * {@code hoveredSlot} 计算之前触发，摘掉的槽位当帧就不再绘制、不再接受悬停。
 */
public final class CreativeInventorySlots {

    private CreativeInventorySlots() {}

    public static void install() {
        NeoForge.EVENT_BUS.addListener(CreativeInventorySlots::onBackground);
    }

    private static void onBackground(ContainerScreenEvent.Render.Background event) {
        if (!(event.getContainerScreen() instanceof CreativeModeInventoryScreen screen)) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return;
        }
        AbstractContainerMenu picker = screen.getMenu();
        AbstractContainerMenu inventory = minecraft.player.inventoryMenu;
        int auxCount = SlotBookings.keys(inventory).size();
        if (auxCount <= 0) {
            return;
        }
        // 物品栏页 = inventoryMenu 全部槽位各包一层 + 末尾销毁格，其余页是固定的 54 格
        if (picker.slots.size() != inventory.slots.size() + 1) {
            return;
        }
        int firstAux = inventory.slots.size() - auxCount;
        for (int i = picker.slots.size() - 2; i >= firstAux; i--) {
            picker.slots.remove(i);
        }
    }
}
