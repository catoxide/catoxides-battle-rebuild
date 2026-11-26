package example.contentpack.containeroverhaul.client;

import com.catoxide.catoxidesbattlerebuild.core.ui.IUiEditTarget;
import com.catoxide.catoxidesbattlerebuild.core.ui.UiRect;
import example.contentpack.containeroverhaul.ContainerOverhaulPack;
import example.contentpack.containeroverhaul.ui.RecipeBookLayout;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.resources.ResourceLocation;

/**
 * 小绿书（原版配方书）在 F8 里的位置声明（Q4/Q5：功能照旧，位置玩家定）。
 *
 * <p>书仍然由原版 {@code RecipeBookComponent} 画与响应，这里只给一个矩形：默认贴主面板左侧、
 * 竖直居中；F8 拖动写入元素偏移（{@code ui-layout.json} 的 {@code elements} 段）。
 *
 * <p>书是常驻可拖的：关着也能在 F8 里摆位置，打开时直接出现在摆好的地方。
 * 尺寸固定 147×166（缩放暂不做），所以这里只声明位置，不改书自身大小。
 *
 * <p>打开/关闭不再移动主面板：原版「书可见就把 leftPos 右移」的让位在本屏被取消，
 * 面板位置只由布局偏移决定。
 */
public final class RecipeBookPanel implements IUiEditTarget {

    public static final RecipeBookPanel INSTANCE = new RecipeBookPanel();

    public static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(ContainerOverhaulPack.ID, "recipe_book");

    private int offsetX;
    private int offsetY;

    private RecipeBookPanel() {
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
        return new UiRect(
                RecipeBookLayout.defaultX(screen.getGuiLeft()),
                RecipeBookLayout.defaultY(screen.height),
                RecipeBookLayout.WIDTH, RecipeBookLayout.HEIGHT);
    }

    /** 实际矩形 = 基准矩形 + 本元素的偏移；渲染与命中都用它。 */
    public UiRect currentBounds(AbstractContainerScreen<?> screen) {
        return baseBounds(screen).offset(offsetX, offsetY);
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
