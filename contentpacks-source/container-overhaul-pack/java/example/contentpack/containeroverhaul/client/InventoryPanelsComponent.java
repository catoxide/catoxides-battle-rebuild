package example.contentpack.containeroverhaul.client;

import java.util.ArrayList;
import java.util.List;

import com.catoxide.catoxidesbattlerebuild.core.ui.UiRect;
import example.contentpack.containeroverhaul.ui.Panel;
import example.contentpack.containeroverhaul.ui.SidePanel;
import example.contentpack.containeroverhaul.ui.SidePanelMounts;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;

/**
 * 物品栏靠悬浮板：声明一整块同层整板，渲染器按纯板身画（格底另行补）。
 *
 * <p>行数来自当前解锁数（{@code View#rows()} → Curios 扩容件），每帧现算，装备/卸下后立刻变高变矮。
 *
 * <p>格底跟着面板一起声明（1.21 的原版 {@code renderSlot} 只画物品与悬停高亮）：
 * 格底位置就是槽位坐标左上各 1px，锁着的行不画。
 */
final class InventoryPanelsComponent implements ContainerUiComponent {

    @Override
    public boolean present(AbstractContainerScreen<?> screen) {
        return SidePanelMounts.view(screen.getMenu()) != null;
    }

    @Override
    public void placeSlots(AbstractContainerScreen<?> screen) {
        SidePanelMounts.View view = SidePanelMounts.view(screen.getMenu());
        if (view == null) {
            return;
        }
        SidePanelLayout.InventoryBoard board = SidePanelLayout.storage();
        board.syncResize(screen);
        board.place(view, screen.getXSize());
    }

    @Override
    public List<Panel> declare(AbstractContainerScreen<?> screen) {
        SidePanelMounts.View view = SidePanelMounts.view(screen.getMenu());
        if (view == null) {
            return List.of();
        }
        SidePanelLayout.InventoryBoard board = SidePanelLayout.storage();

        int rows = view.rows();
        int unlocked = view.unlocked();
        int boardX = screen.getGuiLeft() + SidePanel.boardX(screen.getXSize()) + board.offsetX();
        int boardY = screen.getGuiTop() + SidePanel.boardY(view.hotbarY(), rows) + board.offsetY();
        UiRect boardRect = new UiRect(boardX, boardY, SidePanel.ROW_WIDTH, SidePanel.boardHeight(rows));

        List<UiRect> boardCells = new ArrayList<>();
        for (Slot slot : view.itemSlots()) {
            if (slot.getContainerSlot() >= unlocked) {
                break;
            }
            boardCells.add(cell(screen, slot));
        }
        return List.of(Panel.body(boardRect, Panel.FLOATING, boardCells));
    }

    /** 格底 = 槽位坐标左上各 1px（原版 renderSlot 画在 slot.x-1），18×18 原版 slot 精灵。 */
    private static UiRect cell(AbstractContainerScreen<?> screen, Slot slot) {
        return new UiRect(screen.getGuiLeft() + slot.x - 1, screen.getGuiTop() + slot.y - 1,
                PanelPainter.SLOT_SIZE, PanelPainter.SLOT_SIZE);
    }
}
