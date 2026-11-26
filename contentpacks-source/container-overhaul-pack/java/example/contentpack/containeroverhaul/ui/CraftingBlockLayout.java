package example.contentpack.containeroverhaul.ui;

import com.catoxide.catoxidesbattlerebuild.core.ui.UiRect;

/**
 * 合成块的几何：把原版贴图里的合成区整块裁下来装进自己的 4px 外框，作为独立模块浮动（Q2）。
 *
 * <p>两套版式，槽位全部落在原版格位上：
 * <ul>
 *   <li><b>2×2（未解锁）</b>：裁 {@code inventory.png} 的 {@code (96,16)} 起 76×38 —— 与原版
 *       物品栏那块合成区一个像素不差（结果格 0、网格 1–4）；</li>
 *   <li><b>3×3（解锁后）</b>：裁 {@code crafting_table.png} 的 {@code (29,16)} 起 117×54 ——
 *       工作台的结果框、3×3 格线、箭头都在里面（结果格 0、网格 1–9）。</li>
 * </ul>
 * 两套都用同一张面板 skin 现画外框，尺寸差只是声明不同，合并/覆盖求解会自动跟着变。
 *
 * <p>原位置要擦掉：主外框的留白洞里露出的是原版物品栏贴图，2×2 合成区正是它的一部分。
 * {@link #eraseRect} 是贴图里那块合成区的面板坐标，先铺板身色再画外框，洞就是空的。
 *
 * <p>槽位是菜单下标：结果 = 0，网格 = 1 起。未解锁时网格只摆前 4 格（2×2 语义），
 * 其余 5 格返回 {@code null} —— 由组件推到屏外，眼不见、点不到；配方书也只认前 4 格
 * （{@code getSize()=5}，见 {@code SurvivalMenu}）。
 *
 * <p>默认落在主外框下方（截线外 4px），F8 可拖；配方书按钮挂在块右缘，跟着块一起走。
 */
public final class CraftingBlockLayout {

    /** 2×2 版式：原版物品栏贴图里的裁切区（左上角与尺寸，贴图坐标 = 面板局部坐标）。 */
    public static final int SOURCE_X = 96;
    public static final int SOURCE_Y = 16;
    public static final int ART_WIDTH = 76;
    public static final int ART_HEIGHT = 38;

    /**
     * 3×3 版式：原版工作台贴图的裁切区。实测（2026-11-25 读 {@code crafting_table.png} 像素）：
     * 格线框 x=29..82 / y=16..69，结果框 119..145 / 30..55，箭头 100..112 / 35..49，
     * 外接矩形即 117×54。
     */
    public static final int TABLE_SOURCE_X = 29;
    public static final int TABLE_SOURCE_Y = 16;
    public static final int TABLE_ART_WIDTH = 117;
    public static final int TABLE_ART_HEIGHT = 54;

    /** 外框角宽（= 面板 skin 的角），与格子在板内的内边同一个值。 */
    public static final int EDGE = 4;
    /** 裁切区与外框之间留的板身灰。 */
    public static final int PAD = 4;

    public static final int WIDTH = EDGE * 2 + PAD * 2 + ART_WIDTH;
    public static final int HEIGHT = EDGE * 2 + PAD * 2 + ART_HEIGHT;
    public static final int TABLE_WIDTH = EDGE * 2 + PAD * 2 + TABLE_ART_WIDTH;
    public static final int TABLE_HEIGHT = EDGE * 2 + PAD * 2 + TABLE_ART_HEIGHT;

    /** 默认位置（面板局部）：主外框外侧底边 87 再留 4px 缝。 */
    public static final int DEFAULT_X = 4;
    public static final int DEFAULT_Y = 91;

    /** 菜单里的合成槽：0 = 结果格，1–9 = 网格（3×3 时用满，未解锁只用 1–4）。 */
    public static final int RESULT_SLOT = 0;
    public static final int GRID_FIRST_SLOT = 1;
    public static final int GRID_SLOTS = 9;
    /** 未解锁时露出来的网格格数（2×2）。 */
    public static final int LOCKED_GRID_SLOTS = 4;
    /** 藏起来的格：坐标推到屏幕外（槽位仍是菜单的一部分，只是看不见、点不到）。 */
    public static final int HIDDEN = -9999;

    /** 2×2 槽偏移（菜单槽 0–4，原版槽位 - 裁切起点 + 块内留白）。 */
    private static final int[] NARROW_DX = {66, 10, 28, 10, 28};
    private static final int[] NARROW_DY = {20, 10, 10, 28, 28};

    /** 3×3 结果格：原版内容坐标 (124,35) 换成块内偏移。 */
    private static final int TABLE_RESULT_DX = 124 - TABLE_SOURCE_X + EDGE + PAD;
    private static final int TABLE_RESULT_DY = 35 - TABLE_SOURCE_Y + EDGE + PAD;

    /** 配方书按钮：块右缘外 2px，竖直方向靠上；尺寸沿用原版按钮。 */
    public static final int BOOK_BUTTON_GAP = 2;
    public static final int BOOK_BUTTON_WIDTH = 20;
    public static final int BOOK_BUTTON_HEIGHT = 18;
    public static final int BOOK_BUTTON_DY = 8;

    private CraftingBlockLayout() {
    }

    /** 这一版式的块宽 / 块高。 */
    public static int width(boolean wide) {
        return wide ? TABLE_WIDTH : WIDTH;
    }

    public static int height(boolean wide) {
        return wide ? TABLE_HEIGHT : HEIGHT;
    }

    /** 基准矩形（不含 F8 偏移）：贴着面板左上角推出，位置见 {@link #DEFAULT_X}/{@link #DEFAULT_Y}。 */
    public static UiRect baseBounds(int guiLeft, int guiTop, boolean wide) {
        return new UiRect(guiLeft + DEFAULT_X, guiTop + DEFAULT_Y, width(wide), height(wide));
    }

    /** 原版子图在屏上的目标矩形（块内留白之后）。 */
    public static UiRect artRect(int blockX, int blockY, boolean wide) {
        return new UiRect(blockX + EDGE + PAD, blockY + EDGE + PAD,
                wide ? TABLE_ART_WIDTH : ART_WIDTH, wide ? TABLE_ART_HEIGHT : ART_HEIGHT);
    }

    /** 原版贴图里那块 2×2 合成区的面板坐标：铺板身色把它擦掉（两种版式共用同一块）。 */
    public static UiRect eraseRect(int guiLeft, int guiTop) {
        return new UiRect(guiLeft + SOURCE_X, guiTop + SOURCE_Y, ART_WIDTH, ART_HEIGHT);
    }

    /**
     * 合成槽的落点。
     *
     * @return 屏幕坐标下的 16×16 槽位；不属于本块、或这一版式里被藏起来的格返回 {@code null}
     */
    public static UiRect slotRect(int blockX, int blockY, int menuSlot, boolean wide) {
        if (menuSlot == RESULT_SLOT) {
            if (wide) {
                return new UiRect(blockX + TABLE_RESULT_DX, blockY + TABLE_RESULT_DY, 16, 16);
            }
            return new UiRect(blockX + NARROW_DX[0], blockY + NARROW_DY[0], 16, 16);
        }
        int cell = menuSlot - GRID_FIRST_SLOT;
        if (cell < 0 || cell >= GRID_SLOTS) {
            return null;
        }
        if (!wide) {
            if (cell >= LOCKED_GRID_SLOTS) {
                return null;
            }
            return new UiRect(blockX + NARROW_DX[menuSlot], blockY + NARROW_DY[menuSlot], 16, 16);
        }
        int column = cell % 3;
        int row = cell / 3;
        return new UiRect(blockX + EDGE + PAD + 1 + column * 18, blockY + EDGE + PAD + 1 + row * 18, 16, 16);
    }

    public static UiRect bookButtonBounds(int blockX, int blockY, boolean wide) {
        return new UiRect(blockX + width(wide) + BOOK_BUTTON_GAP, blockY + BOOK_BUTTON_DY,
                BOOK_BUTTON_WIDTH, BOOK_BUTTON_HEIGHT);
    }

    /**
     * 「点在这块上一律不算点屏外」的矩形：块本身 + 右侧配方书按钮。
     *
     * <p>按钮落在 176 宽的面板之外，按钮自身不响应时原版会算成点屏外，
     * 手上拿着物品就丢出去了；这个矩形是 {@code hasClickedOutside} 的补集。
     */
    public static UiRect hitArea(int blockX, int blockY, boolean wide) {
        return new UiRect(blockX, blockY,
                width(wide) + BOOK_BUTTON_GAP + BOOK_BUTTON_WIDTH,
                Math.max(height(wide), BOOK_BUTTON_DY + BOOK_BUTTON_HEIGHT));
    }
}
