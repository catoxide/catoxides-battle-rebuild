package example.contentpack.containeroverhaul.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import com.catoxide.catoxidesbattlerebuild.core.ui.UiRect;
import example.contentpack.containeroverhaul.ui.Panel;
import example.contentpack.containeroverhaul.ui.PanelCover;
import example.contentpack.containeroverhaul.ui.PanelMerge;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ContainerScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * 容器屏自绘部件的入口：收集各部件声明的面板，合并、求解覆盖矩形、画框、补格底。
 *
 * <p>挂在 {@code ContainerScreenEvent.Render.Background}：该事件在原版槽位循环之前触发
 * （{@code AbstractContainerScreen#render:137}），所以面板在物品下面；此时 Pose 还没平移到
 * {@code leftPos/topPos}（平移到 {@code :146} 才发生），坐标由部件自己加上屏幕原点。
 *
 * <p>合并与覆盖求解只在这一屏的声明变化时重算：每帧照常问部件要声明（摆槽位是必须的），
 * 声明与上次逐字段相同就直接复用上帧的结果。面板尺寸、偏移、解锁行数、窗口缩放都会改变声明，
 * 所以「调整中就重算、不动就不算」是自动成立的，不需要另行判定编辑状态。
 *
 * <p>叠放顺序 = 声明顺序：先是原版容器屏上半部分的外框，再是悬浮板。外框与悬浮板隔着
 * 不超过 4px 的缝正对、或悬浮板整块嵌在外框里时并成一组，合成一块面板
 * （{@link PanelMerge} → {@link PanelCover}）；组的外框取并包围盒，模块伸出去的部分让主框跟着长大。
 */
public final class ContainerUiRenderer {

    private static final List<ContainerUiComponent> COMPONENTS = List.of(
            new ContainerUpperPanelComponent(),
            new InventoryPanelsComponent(),
            new CuriosAreaComponent(),
            new CraftingBlockComponent());

    /** 一屏一份计划；屏被关掉后随 WeakHashMap 一起回收。 */
    private static final Map<AbstractContainerScreen<?>, Layout> LAYOUTS = new WeakHashMap<>();

    private ContainerUiRenderer() {}

    public static void init() {
        // HIGHEST：先画我们的板，别把同样挂在 Background 上的第三方按钮（IPN 的整理/一键导入）盖掉。
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, ContainerUiRenderer::onBackground);
    }

    private static void onBackground(ContainerScreenEvent.Render.Background event) {
        AbstractContainerScreen<?> screen = event.getContainerScreen();
        GuiGraphics graphics = event.getGuiGraphics();
        List<Panel> panels = new ArrayList<>();
        for (ContainerUiComponent component : COMPONENTS) {
            if (!component.present(screen)) {
                continue;
            }
            component.placeSlots(screen);
            // 铺底必须在画框之前：外框内部留给原版子图的洞靠它打底，被搬走的原版残渣也靠它擦
            component.paintBackdrop(graphics, screen);
            panels.addAll(component.declare(screen));
        }

        Layout layout = LAYOUTS.get(screen);
        if (layout == null || !layout.panels().equals(panels)) {
            List<PanelCover.Cover> covers = new ArrayList<>();
            for (PanelMerge.Group group : PanelMerge.merge(panels)) {
                covers.add(PanelCover.solve(group, PanelPainter.CORNER));
            }
            layout = new Layout(panels, covers);
            LAYOUTS.put(screen, layout);
        }

        for (PanelCover.Cover cover : layout.covers()) {
            PanelPainter.paint(graphics, cover);
        }
        // 板身盖掉的原版子图在面板之后补，格底最后补：三层顺序固定，不按部件交错画。
        for (ContainerUiComponent component : COMPONENTS) {
            if (component.present(screen)) {
                component.paintOverlay(graphics, screen);
            }
        }
        for (PanelCover.Cover cover : layout.covers()) {
            for (UiRect cell : cover.cells()) {
                PanelPainter.paintSlot(graphics, cell.x(), cell.y());
            }
        }
    }

    /** 声明就是缓存键：矩形、层级、画法、格底任何一处变了都重算。 */
    private record Layout(List<Panel> panels, List<PanelCover.Cover> covers) {
    }
}
