package example.contentpack.containeroverhaul.client;

import com.catoxide.catoxidesbattlerebuild.core.ui.IUiEditTarget;
import com.catoxide.catoxidesbattlerebuild.core.ui.UiRect;
import example.contentpack.containeroverhaul.ContainerOverhaulPack;
import example.contentpack.containeroverhaul.curios.CuriosAccess;
import example.contentpack.containeroverhaul.curios.CuriosCompat;
import example.contentpack.containeroverhaul.ui.CuriosAreaLayout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.resources.ResourceLocation;

/**
 * Curios 功能区的浮板（Q6 壳 / Q13-V2）。
 *
 * <p>占原版 2×2 合成区的位置（合成区已搬进合成块）：顶边对齐合成区贴图起点、左缘贴着
 * 副手格底右边，行数往下长（见 {@link CuriosAreaLayout}）。它是一块整板现画的 BODY 面板，
 * 与主外框并成同一组 —— 主外框那圈是「换皮」，功能区是挂进去的模块。
 *
 * <p>偏移由 hud-layout-pack 的 F8 容器编辑模式下发（{@link IUiEditTarget}）；没有布局包时
 * 偏移恒为 0 = 本包算的基准位置（R3）。
 *
 * <p>出场条件三件同时成立：这一屏是生存玩家菜单（{@link AbstractSurvivalScreen}）、Curios 装了、
 * 可见槽不为空。任一不成立整块不出场（R3：没有 Curios 时屏与原版无差别）。
 */
public final class CuriosAreaPanel implements IUiEditTarget {

    public static final CuriosAreaPanel INSTANCE = new CuriosAreaPanel();

    public static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(ContainerOverhaulPack.ID, "curios_area");

    private int offsetX;
    private int offsetY;

    private CuriosAreaPanel() {
    }

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public boolean present(AbstractContainerScreen<?> screen) {
        if (!(screen instanceof AbstractSurvivalScreen<?>) || !CuriosCompat.available()) {
            return false;
        }
        return !CuriosAccess.cells(Minecraft.getInstance().player).isEmpty();
    }

    @Override
    public UiRect baseBounds(AbstractContainerScreen<?> screen) {
        return baseBounds(screen, count());
    }

    static UiRect baseBounds(AbstractContainerScreen<?> screen, int count) {
        return new UiRect(
                screen.getGuiLeft() + CuriosAreaLayout.dockedX(),
                screen.getGuiTop() + CuriosAreaLayout.top(),
                CuriosAreaLayout.width(), CuriosAreaLayout.height(count));
    }

    /** 实际位置 = 基准矩形 + 本元素的偏移。 */
    public UiRect currentBounds(AbstractContainerScreen<?> screen, int count) {
        UiRect base = baseBounds(screen, count);
        return new UiRect(base.x() + offsetX, base.y() + offsetY, base.width(), base.height());
    }

    /** 当前能显示的槽数；Curios 缺席或没登录时是 0。只在 {@code available()} 之后才碰 Curios 类。 */
    public int count() {
        if (!CuriosCompat.available()) {
            return 0;
        }
        return CuriosAccess.cells(Minecraft.getInstance().player).size();
    }

    @Override
    public int offsetX() {
        return offsetX;
    }

    @Override
    public int offsetY() {
        return offsetY;
    }

    @Override
    public void setOffset(int x, int y) {
        offsetX = x;
        offsetY = y;
    }
}
