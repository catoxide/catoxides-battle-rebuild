package example.contentpack.tech.client;

import com.catoxide.catoxidesbattlerebuild.core.ui.IUiEditTarget;
import com.catoxide.catoxidesbattlerebuild.core.ui.UiEditTargets;
import com.catoxide.catoxidesbattlerebuild.core.ui.UiRect;
import example.contentpack.tech.client.layout.TechLayoutLoader;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * 研究屏里能在 F8 里单独拖的三块：树画布 / 研究条 / 右列。
 *
 * <p>基准矩形永远取分栏引擎解出来的那一份（不含偏移）；偏移由 hud-layout-pack 下发，
 * 屏在摆面板、画内容、放槽时叠加。分栏结构仍归 tech-tree 的布局文件，
 * 这里只登记「哪些块可以被单独挪」。
 */
public final class TechUiTargets {

    private static final String NAMESPACE = "tech_tree_pack";

    private static final CanvasTarget CANVAS = new CanvasTarget();
    private static final ResearchTarget RESEARCH = new ResearchTarget();
    private static final RightColumnTarget RIGHT_COLUMN = new RightColumnTarget();

    private TechUiTargets() {}

    /** 由包的客户端初始化调用一次（纯静态登记，没有布局包时零副作用）。 */
    public static void register() {
        UiEditTargets.register(CANVAS);
        UiEditTargets.register(RESEARCH);
        UiEditTargets.register(RIGHT_COLUMN);
    }

    public static IUiEditTarget canvas() {
        return CANVAS;
    }

    public static IUiEditTarget research() {
        return RESEARCH;
    }

    public static IUiEditTarget rightColumn() {
        return RIGHT_COLUMN;
    }

    private abstract static class Target implements IUiEditTarget {

        private int offsetX;
        private int offsetY;

        @Override
        public final int offsetX() {
            return offsetX;
        }

        @Override
        public final int offsetY() {
            return offsetY;
        }

        @Override
        public final void setOffset(int x, int y) {
            offsetX = x;
            offsetY = y;
        }

        abstract @Nullable UiRect bounds(TechTreeScreen screen);

        @Override
        public final boolean present(AbstractContainerScreen<?> screen) {
            return screen instanceof TechTreeScreen tech && bounds(tech) != null;
        }

        @Override
        public final UiRect baseBounds(AbstractContainerScreen<?> screen) {
            UiRect rect = screen instanceof TechTreeScreen tech ? bounds(tech) : null;
            return rect == null ? new UiRect(0, 0, 0, 0) : rect;
        }
    }

    private static final class CanvasTarget extends Target {

        @Override
        public ResourceLocation id() {
            return ResourceLocation.fromNamespaceAndPath(NAMESPACE, "canvas");
        }

        @Override
        UiRect bounds(TechTreeScreen screen) {
            return screen.enginePanelRect(TechLayoutLoader.PANEL_CANVAS);
        }
    }

    private static final class ResearchTarget extends Target {

        @Override
        public ResourceLocation id() {
            return ResourceLocation.fromNamespaceAndPath(NAMESPACE, "research");
        }

        @Override
        UiRect bounds(TechTreeScreen screen) {
            return screen.enginePanelRect(TechLayoutLoader.PANEL_RESEARCH);
        }
    }

    /** 右列整体（目标 / 进度 / 物品栏 / 交付）：折叠后只剩窄条时也能拖。 */
    private static final class RightColumnTarget extends Target {

        @Override
        public ResourceLocation id() {
            return ResourceLocation.fromNamespaceAndPath(NAMESPACE, "right_column");
        }

        @Override
        UiRect bounds(TechTreeScreen screen) {
            return screen.engineRightColumnRect();
        }
    }
}
