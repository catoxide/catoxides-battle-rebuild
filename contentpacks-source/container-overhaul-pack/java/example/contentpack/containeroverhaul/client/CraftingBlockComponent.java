package example.contentpack.containeroverhaul.client;

import com.catoxide.catoxidesbattlerebuild.core.ui.AuxPanels;
import com.catoxide.catoxidesbattlerebuild.core.ui.UiRect;
import example.contentpack.containeroverhaul.ui.CraftingBlockLayout;
import example.contentpack.containeroverhaul.ui.Panel;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * 合成块：原版那块合成区从主功能块里搬出来，独立成块（Q2），按解锁状态显示 2×2 或 3×3。
 *
 * <p>三件事：把菜单里的结果格与网格挪到块里（{@link AuxPanels#moveSlot}，纯客户端、
 * 服务端仍按槽位下标处理，行为还是原版）；把原位置的原版 2×2 贴图铺平；把裁下来的
 * 原版子图（{@code inventory.png} 的 2×2 / {@code crafting_table.png} 的 3×3）画在块里。
 *
 * <p>未解锁时网格只摆前 4 格，后 5 格推到屏幕外（{@link CraftingBlockLayout#HIDDEN}）：
 * 菜单里它们仍在，但看不见、点不到，配方书也只认 2×2（见 {@code SurvivalMenu}）。
 *
 * <p>面板声明成 {@link Panel.Mode#BODY} 的整板：与主外框（4px 外框 + 原版贴图）跨画法合并 ——
 * 默认位置贴着主外框下沿 4px，合并后主框把这块也圈进去。原位置的原版贴图在
 * {@code paintBackdrop} 擦掉；裁下来的原版子图在 {@code paintOverlay} 画 ——
 * 板身会把自己的矩形涂满，子图必须画在板身之后。
 */
final class CraftingBlockComponent implements ContainerUiComponent {

    private static final ResourceLocation CRAFTING_TABLE_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/gui/container/crafting_table.png");

    @Override
    public boolean present(AbstractContainerScreen<?> screen) {
        return screen instanceof AbstractSurvivalScreen<?>;
    }

    @Override
    public void placeSlots(AbstractContainerScreen<?> screen) {
        if (!(screen instanceof AbstractSurvivalScreen<?> survival)) {
            return;
        }
        boolean wide = survival.crafting3x3();
        UiRect block = CraftingBlockPanel.INSTANCE.currentBounds(screen);
        int slotCount = Math.min(survival.craftingSlots(), screen.getMenu().slots.size());
        for (int menuSlot = CraftingBlockLayout.RESULT_SLOT; menuSlot < slotCount; menuSlot++) {
            UiRect target = CraftingBlockLayout.slotRect(block.x(), block.y(), menuSlot, wide);
            // Slot.x/y 是面板局部坐标（原版画/命中都自己加 leftPos/topPos），块矩形是屏幕坐标
            int x = target == null ? CraftingBlockLayout.HIDDEN : target.x() - screen.getGuiLeft();
            int y = target == null ? CraftingBlockLayout.HIDDEN : target.y() - screen.getGuiTop();
            AuxPanels.moveSlot(screen.getMenu().slots.get(menuSlot), x, y);
        }
    }

    @Override
    public void paintBackdrop(GuiGraphics graphics, AbstractContainerScreen<?> screen) {
        // 主外框的留白洞露出的是原版贴图，2×2 合成区正是其中一块：先铺平，洞才是空的。
        PanelPainter.paintBody(graphics,
                CraftingBlockLayout.eraseRect(screen.getGuiLeft(), screen.getGuiTop()));
    }

    @Override
    public void paintOverlay(GuiGraphics graphics, AbstractContainerScreen<?> screen) {
        UiRect block = CraftingBlockPanel.INSTANCE.currentBounds(screen);
        boolean wide = screen instanceof AbstractSurvivalScreen<?> survival && survival.crafting3x3();
        UiRect art = CraftingBlockLayout.artRect(block.x(), block.y(), wide);
        graphics.blit(wide ? CRAFTING_TABLE_TEXTURE : AbstractContainerScreen.INVENTORY_LOCATION,
                art.x(), art.y(),
                wide ? CraftingBlockLayout.TABLE_SOURCE_X : CraftingBlockLayout.SOURCE_X,
                wide ? CraftingBlockLayout.TABLE_SOURCE_Y : CraftingBlockLayout.SOURCE_Y,
                art.width(), art.height());
    }

    @Override
    public List<Panel> declare(AbstractContainerScreen<?> screen) {
        return List.of(Panel.body(CraftingBlockPanel.INSTANCE.currentBounds(screen), Panel.FLOATING, List.of()));
    }
}
