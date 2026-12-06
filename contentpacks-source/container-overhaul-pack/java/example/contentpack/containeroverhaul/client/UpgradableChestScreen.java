package example.contentpack.containeroverhaul.client;

import example.contentpack.containeroverhaul.chest.UpgradableChestMenu;
import example.contentpack.containeroverhaul.ui.SidePanelMounts;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.InventoryMenu;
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
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        // NeoForge 的 AbstractContainerScreen.render 只负责背景/槽位/前景，不再替子类调
        // renderTooltip；原版 ContainerScreen/AbstractFurnaceScreen 都是子类自己补这一行。
        // 漏掉时物品图标正常、所有物品名悬浮窗都不出现。
        this.renderTooltip(graphics, mouseX, mouseY);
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

        // 有悬浮板时玩家格/追加格交给浮板画；否则会在底边留下搬走前的格底残影，
        // 而且那些格子已经不在原位置，点不中。
        boolean floating = SidePanelMounts.view(this.menu) != null;
        for (Slot slot : this.menu.slots) {
            if (floating && slot.index >= this.menu.ownedSlotCount()) {
                continue;
            }
            if (slot.x < 0 || slot.y < 0 || slot.x >= this.imageWidth || slot.y >= this.imageHeight) {
                continue;
            }
            PanelPainter.paintSlot(graphics, this.leftPos + slot.x - 1, this.topPos + slot.y - 1);
        }

        // 空槽的"虚影"提示（和原版装备/副手槽一样）：贴图来自 texture-forge 的 GUI 流水线，
        // 槽 ↔ 贴图的对应关系走菜单里的 slotHints() 接入口，屏幕不再写死画什么。
        for (UpgradableChestMenu.SlotHint hint : this.menu.slotHints()) {
            Slot slot = hint.slot();
            if (slot.getItem().isEmpty()) {
                paintGhost(graphics, this.leftPos + slot.x, this.topPos + slot.y, hint.ghost());
            }
        }
    }

    /** 按 Curios 同款方式画槽位图标：图标是方块图集里的 sprite，用 sprite 重载 blit（不是按路径 blit）。 */
    private void paintGhost(GuiGraphics graphics, int x, int y, ResourceLocation spriteId) {
        TextureAtlasSprite sprite = Minecraft.getInstance()
                .getTextureAtlas(InventoryMenu.BLOCK_ATLAS)
                .apply(spriteId);
        graphics.setColor(1.0F, 1.0F, 1.0F, 0.35F);
        graphics.blit(x, y, 0, 16, 16, sprite);
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        super.renderLabels(graphics, mouseX, mouseY);
        // 展示 / 升级的提示改成槽内虚影（见 renderBg 的 paintDisplayGhost / paintUpgradeGhost），
        // 不再画文字标签 —— 英文 Display/Upgrade 会互相压住、也会压到标题。
    }
}
