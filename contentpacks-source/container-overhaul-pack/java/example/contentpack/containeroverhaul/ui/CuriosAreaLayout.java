package example.contentpack.containeroverhaul.ui;

import com.catoxide.catoxidesbattlerebuild.core.ui.UiRect;

/**
 * Curios 功能区的几何：4 列网格，格距 18，四边各 4px 内边，占原版 2×2 合成区的位置。
 *
 * <p>槽数来自 Curios 数据（其它 mod 也可能加槽），所以行数按格数现算；列数是模块参数，
 * 搓包时定（Q5）。这里只有纯几何，渲染与点击都读同一份坐标。
 *
 * <p>位置口径：顶边对齐原版合成区的贴图起点（{@link CraftingBlockLayout#SOURCE_Y}），
 * 左缘贴着副手格底右边 —— 也就是合成区被搬进合成块后空出来的那一块；行数增加时向下长。
 * 主的 4px 外框留在外面，功能区不像以前那样再贴一次底边框。
 */
public final class CuriosAreaLayout {

    public static final int COLUMNS = 4;
    public static final int SLOT = 18;
    /** 面板 skin 的角宽：也是格子在板内的内边。 */
    public static final int EDGE = 4;
    public static final int INSET = EDGE;

    /** 原版副手格底在物品栏面板里的位置（{@code InventoryMenu} 槽 45 的 x/y 各减 1）。 */
    public static final int OFFHAND_CELL_X = 76;
    public static final int OFFHAND_CELL_Y = 61;
    /** 副手格底与功能区外框之间留 2px。 */
    public static final int DOCK_GAP = 2;
    /** 功能区最后一行格底与外框之间留 4px。 */
    public static final int BOTTOM_PAD = 4;
    /** 顶边对齐原版 2×2 合成区的贴图起点（合成块擦除区同一条线）。 */
    public static final int ANCHOR_Y = CraftingBlockLayout.SOURCE_Y;

    private CuriosAreaLayout() {
    }

    public static int columns() {
        return COLUMNS;
    }

    public static int rows(int count) {
        if (count <= 0) {
            return 1;
        }
        return (count + COLUMNS - 1) / COLUMNS;
    }

    public static int width() {
        return INSET * 2 + COLUMNS * SLOT;
    }

    public static int height(int count) {
        return INSET * 2 + rows(count) * SLOT + BOTTOM_PAD;
    }

    /** 左缘（相对面板左边）：副手格底右边空 {@link #DOCK_GAP}，也就是原合成区的左边界。 */
    public static int dockedX() {
        return OFFHAND_CELL_X + SLOT + DOCK_GAP;
    }

    /** 顶边（相对面板顶边）：对齐原版 2×2 合成区，行数增加时往下长。 */
    public static int top() {
        return ANCHOR_Y;
    }

    /** 格底左上角（相对功能区左上角）。物品画在格底内缩 1px 处。 */
    public static int cellX(int left, int col) {
        return left + INSET + col * SLOT;
    }

    public static int cellY(int top, int row) {
        return top + INSET + row * SLOT;
    }

    public static int column(int cell) {
        return cell % COLUMNS;
    }

    public static int row(int cell) {
        return cell / COLUMNS;
    }

    /** 第 {@code cell} 个格底在屏上的矩形（左上角 + 18×18），面板、点击、绘制共用。 */
    public static UiRect cellRect(UiRect area, int cell) {
        return new UiRect(
                cellX(area.x(), column(cell)),
                cellY(area.y(), row(cell)),
                SLOT, SLOT);
    }
}
