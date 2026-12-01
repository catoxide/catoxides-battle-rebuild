package example.contentpack.containeroverhaul.client;

import example.contentpack.containeroverhaul.chest.UpgradableChestMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

/**
 * 可升级箱子的容器屏：按菜单当前档位现算尺寸（3 列 / 9 列、0–5 行），
 * 存储格 + 1 个升级槽 + 玩家物品栏。
 *
 * <p>不依赖原版箱子贴图：底板和格底都由本包画，尺寸跟着档位变。升级槽永远空着
 * （材料放进去就被消耗），格底照常显示。
 */
public class UpgradableChestScreen extends AbstractContainerScreen<UpgradableChestMenu> {

    public UpgradableChestScreen(UpgradableChestMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = 176;
        this.imageHeight = menu.imageHeight();
        this.titleLabelX = 8;
        this.titleLabelY = 6;
        this.inventoryLabelX = 8;
        this.inventoryLabelY = menu.imageHeight() - 99;
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = this.leftPos;
        int y = this.topPos;
        int right = x + this.imageWidth;
        int bottom = y + this.imageHeight;

        // 简单的容器底板：面 + 一圈暗边（之后换贴图时只改这里）
        graphics.fill(x, y, right, bottom, 0xFFC6C6C6);
        graphics.fill(x, y, right, y + 1, 0xFFFFFFFF);
        graphics.fill(x, y, x + 1, bottom, 0xFFFFFFFF);
        graphics.fill(x, bottom - 1, right, bottom, 0xFF555555);
        graphics.fill(right - 1, y, right, bottom, 0xFF555555);

        for (Slot slot : this.menu.slots) {
            // 只画这一屏自己的格：SidePanelMounts 追加的背包行/升级槽在 placeSlots 之前
            // 还停在默认初值（x=184+，在面板外），画出来就是右下角多出来的那块框。
            if (slot.x < 0 || slot.y < 0 || slot.x >= this.imageWidth || slot.y >= this.imageHeight) {
                continue;
            }
            PanelPainter.paintSlot(graphics, this.leftPos + slot.x - 1, this.topPos + slot.y - 1);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        super.renderLabels(graphics, mouseX, mouseY);
        label(graphics, this.menu.displaySlot(), "container.sagittarius.chest.display");
        label(graphics, this.menu.upgradeSlot(), "container.sagittarius.chest.upgrade");
    }

    /** 展示 / 升级两个特殊槽的上方小标；坐标是面板局部坐标（Pose 已平移到面板原点）。 */
    private void label(GuiGraphics graphics, Slot slot, String key) {
        Component text = Component.translatable(key);
        int width = this.font.width(text);
        graphics.drawString(this.font, text, slot.x + 9 - width / 2, slot.y - 10, 0x404040, false);
    }
}
