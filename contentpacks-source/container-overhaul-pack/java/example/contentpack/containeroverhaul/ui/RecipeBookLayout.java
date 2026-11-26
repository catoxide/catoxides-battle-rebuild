package example.contentpack.containeroverhaul.ui;

/**
 * 原版配方书（小绿书）的几何：尺寸固定 147×166（缩放暂不做），位置由 F8 偏移决定。
 *
 * <p>组件自己只认「屏幕尺寸」：{@code x = (width - 147) / 2 - xOffset}、
 * {@code y = (height - 166) / 2}，{@code xOffset} 在宽屏下是 86、窄屏（{@code width < 379}）下是 0。
 * 要让它落在任意左上角，就把这两条公式反解成 {@code width}/{@code height}，由 core 的
 * {@code IRecipeBookGeometry} 注入 —— 书自己、搜索框、分页与命中区会一起移动。
 *
 * <p>默认位置：主面板左缘外 {@link #PANEL_GAP}、竖直方向在屏幕里居中（原版的竖直口径）。
 */
public final class RecipeBookLayout {

    /** 原版 {@code RecipeBookComponent.IMAGE_WIDTH/IMAGE_HEIGHT}：固定尺寸。 */
    public static final int WIDTH = 147;
    public static final int HEIGHT = 166;
    /** 原版把书摆在屏幕中心左侧这么多（宽屏）；窄屏不偏。 */
    public static final int OFFSET_X = 86;
    /** 原版 {@code InventoryScreen} 的窄屏门槛。 */
    public static final int NARROW_WIDTH = 379;
    /** 书与主面板之间留 4px。 */
    public static final int PANEL_GAP = 4;

    private RecipeBookLayout() {
    }

    public static boolean narrow(int screenWidth) {
        return screenWidth < NARROW_WIDTH;
    }

    /** 组件内的水平偏移：宽屏 86、窄屏 0。 */
    public static int xOffset(int screenWidth) {
        return narrow(screenWidth) ? 0 : OFFSET_X;
    }

    /** {@code x = (componentWidth - WIDTH) / 2 - xOffset} 的反解。 */
    public static int componentWidth(int x, int screenWidth) {
        return 2 * (x + xOffset(screenWidth)) + WIDTH;
    }

    /** {@code y = (componentHeight - HEIGHT) / 2} 的反解。 */
    public static int componentHeight(int y) {
        return 2 * y + HEIGHT;
    }

    /** 默认左上角 x：主面板左缘外 {@link #PANEL_GAP}（可能为负，由元素偏移的夹边兜底）。 */
    public static int defaultX(int guiLeft) {
        return guiLeft - WIDTH - PANEL_GAP;
    }

    /** 默认左上角 y：与屏幕竖直居中（原版口径）。 */
    public static int defaultY(int screenHeight) {
        return (screenHeight - HEIGHT) / 2;
    }
}
