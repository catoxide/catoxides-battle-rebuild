package example.contentpack.containeroverhaul.client;

import com.catoxide.catoxidesbattlerebuild.core.ui.IUiEditTarget;
import com.catoxide.catoxidesbattlerebuild.core.ui.UiRect;
import example.contentpack.containeroverhaul.ContainerOverhaulPack;
import example.contentpack.containeroverhaul.ui.CraftingBlockLayout;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.resources.ResourceLocation;

/**
 * 合成块的浮板（Q2：主功能块 / 合成块拆开）。
 *
 * <p>只出现在生存玩家菜单上（{@link AbstractSurvivalScreen}）：其它屏要么没这块，
 * 要么有自己的合成区（工作台 3×3），都不该被这块盖住。块的尺寸跟合成区版式走：
 * 未解锁 2×2、解锁后 3×3（{@link AbstractSurvivalScreen#crafting3x3()}）。
 *
 * <p>偏移由 hud-layout-pack 的 F8 容器编辑模式下发（{@link IUiEditTarget}）；没有布局包时
 * 偏移恒为 0 = {@link CraftingBlockLayout} 里的默认位置（R3）。
 */
public final class CraftingBlockPanel implements IUiEditTarget {

    public static final CraftingBlockPanel INSTANCE = new CraftingBlockPanel();

    public static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(ContainerOverhaulPack.ID, "crafting");

    private int offsetX;
    private int offsetY;

    private CraftingBlockPanel() {
    }

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public boolean present(AbstractContainerScreen<?> screen) {
        return screen instanceof AbstractSurvivalScreen<?>;
    }

    @Override
    public UiRect baseBounds(AbstractContainerScreen<?> screen) {
        return CraftingBlockLayout.baseBounds(screen.getGuiLeft(), screen.getGuiTop(), wide(screen));
    }

    /** 这一屏的合成区是不是 3×3 版式。 */
    static boolean wide(AbstractContainerScreen<?> screen) {
        return screen instanceof AbstractSurvivalScreen<?> survival && survival.crafting3x3();
    }

    /** 实际位置 = 基准矩形 + 本元素的偏移。 */
    public UiRect currentBounds(AbstractContainerScreen<?> screen) {
        UiRect base = baseBounds(screen);
        return base.offset(offsetX, offsetY);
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
