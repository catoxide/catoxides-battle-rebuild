package example.contentpack.containeroverhaul.client;

import com.catoxide.catoxidesbattlerebuild.core.ui.UiRect;
import example.contentpack.containeroverhaul.curios.CuriosAccess;
import example.contentpack.containeroverhaul.curios.CuriosCell;
import example.contentpack.containeroverhaul.ui.CuriosAreaLayout;
import example.contentpack.containeroverhaul.ui.Panel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

import java.util.ArrayList;
import java.util.List;

/**
 * Curios 功能区接进面板管线（Q6 壳 / Q13-V2）：把功能区当作一块 {@link Panel.Mode#BODY} 面板
 * 交出去，与主外框并成同一组，由渲染器统一画框、补格底。
 *
 * <p>出场条件是 {@link CuriosAreaPanel#present}：生存玩家菜单、Curios 已装、可见槽不为空。
 * 面板位置与格数都由 {@link CuriosAreaPanel} 现算，所以 F8 拖动、行数变化都会改变声明，
 * 渲染器的缓存随之重算。
 */
final class CuriosAreaComponent implements ContainerUiComponent {

    @Override
    public boolean present(AbstractContainerScreen<?> screen) {
        return CuriosAreaPanel.INSTANCE.present(screen);
    }

    @Override
    public List<Panel> declare(AbstractContainerScreen<?> screen) {
        List<CuriosCell> cells = CuriosAccess.cells(Minecraft.getInstance().player);
        if (cells.isEmpty()) {
            return List.of();
        }
        UiRect area = CuriosAreaPanel.INSTANCE.currentBounds(screen, cells.size());
        List<UiRect> cellRects = new ArrayList<>(cells.size());
        for (int i = 0; i < cells.size(); i++) {
            cellRects.add(CuriosAreaLayout.cellRect(area, i));
        }
        return List.of(Panel.body(area, Panel.FLOATING, cellRects));
    }
}
