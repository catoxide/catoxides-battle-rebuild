package example.contentpack.containeroverhaul.client;

import example.contentpack.containeroverhaul.ui.SidePanelMounts;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * 效果列换边：原版把药水效果画在物品栏右侧（{@code leftPos + imageWidth + 2}），
 * 那里正是悬浮物品栏板的位置，效果图标会压在板子上。
 *
 * <p>NeoForge 给了现成事件（{@code RenderInventoryMobEffects}）：把整列挪到主面板<b>左侧</b>。
 * 有空间就画全尺寸（120 宽 + 2px 缝），不够就紧凑只画图标（32 宽 + 2px 缝）。
 * 原版只在右边有 32px 时才画效果（屏宽 ≥ 244），此时左侧至少也有 34px，所以紧凑版一定放得下，
 * 不需要取消渲染。
 */
public final class EffectColumnShift {

    private static final int FULL_WIDTH = 120 + 2;
    private static final int COMPACT_WIDTH = 32 + 2;

    private EffectColumnShift() {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener(EffectColumnShift::onMobEffects);
    }

    private static void onMobEffects(ScreenEvent.RenderInventoryMobEffects event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen)) {
            return;
        }
        if (SidePanelMounts.view(screen.getMenu()) == null) {
            return;
        }
        int left = screen.getGuiLeft();
        if (left >= FULL_WIDTH + 2) {
            event.setCompact(false);
            event.setHorizontalOffset(left - FULL_WIDTH);
        } else {
            event.setCompact(true);
            event.setHorizontalOffset(left - COMPACT_WIDTH);
        }
    }
}
