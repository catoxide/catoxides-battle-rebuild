package example.contentpack.containeroverhaul.ui;

import com.catoxide.catoxidesbattlerebuild.core.ui.UiRect;
import com.catoxide.catoxidesbattlerebuild.util.LogManager;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Curios 功能区几何的启动自检：行列换算、面板包住全部格子、面板尺寸不含浮点误差。
 *
 * <p>检查「错了一眼看不出来、但会让点击落到隔壁格」的部分。失败用 ERROR 记，
 * 由 {@code scripts/validate-game.ps1} 当成 FAIL 抓出来。
 */
public final class CuriosAreaSelfTest {

    private static final String TAG = "CuriosArea";

    private CuriosAreaSelfTest() {
    }

    public static void run() {
        int passed = 0;
        int failed = 0;
        for (Map.Entry<String, Runnable> test : tests().entrySet()) {
            try {
                test.getValue().run();
                passed++;
            } catch (Throwable error) {
                failed++;
                LogManager.serverError(TAG, "自检失败 [%s]: %s", test.getKey(), error);
            }
        }
        if (failed == 0) {
            LogManager.serverInfo(TAG, "功能区自检通过（%d 项）", passed);
        } else {
            LogManager.serverError(TAG, "功能区自检 %d 项失败 / 共 %d 项", failed, passed + failed);
        }
    }

    private static Map<String, Runnable> tests() {
        Map<String, Runnable> tests = new LinkedHashMap<>();
        tests.put("行数换算", CuriosAreaSelfTest::rowMath);
        tests.put("行列映射", CuriosAreaSelfTest::cellMapping);
        tests.put("格子都在面板内", CuriosAreaSelfTest::cellsInsidePanel);
        tests.put("面板尺寸", CuriosAreaSelfTest::panelSize);
        tests.put("占原合成区位置", CuriosAreaSelfTest::craftingArea);
        tests.put("格底矩形", CuriosAreaSelfTest::cellRectMapping);
        tests.put("并入主框并撑高", CuriosAreaSelfTest::mergesWithMainFrame);
        return tests;
    }

    private static void rowMath() {
        check(CuriosAreaLayout.rows(0) == 1, "0 格也要留 1 行（空板）");
        check(CuriosAreaLayout.rows(1) == 1, "1 格应为 1 行");
        check(CuriosAreaLayout.rows(CuriosAreaLayout.COLUMNS) == 1, "恰好一列应滚动到 1 行");
        check(CuriosAreaLayout.rows(CuriosAreaLayout.COLUMNS + 1) == 2, "多 1 格应换行");
        check(CuriosAreaLayout.rows(CuriosAreaLayout.COLUMNS * 2) == 2, "两整行应仍是 2 行");
        check(CuriosAreaLayout.rows(CuriosAreaLayout.COLUMNS * 2 + 1) == 3, "第三行多 1 格应为 3 行");
    }

    private static void cellMapping() {
        for (int i = 0; i < CuriosAreaLayout.COLUMNS * 3; i++) {
            check(CuriosAreaLayout.column(i) == i % CuriosAreaLayout.COLUMNS,
                    "格 " + i + " 的列号不对");
            check(CuriosAreaLayout.row(i) == i / CuriosAreaLayout.COLUMNS,
                    "格 " + i + " 的行号不对");
        }
    }

    private static void cellsInsidePanel() {
        int left = 37;
        int top = 91;
        for (int count = 1; count <= CuriosAreaLayout.COLUMNS * 3; count++) {
            int width = CuriosAreaLayout.width();
            int height = CuriosAreaLayout.height(count);
            check(height >= (CuriosAreaLayout.rows(count)) * CuriosAreaLayout.SLOT,
                    "面板高度装不下 " + count + " 格");
            for (int i = 0; i < count; i++) {
                int x = CuriosAreaLayout.cellX(left, CuriosAreaLayout.column(i));
                int y = CuriosAreaLayout.cellY(top, CuriosAreaLayout.row(i));
                check(x >= left && x + CuriosAreaLayout.SLOT <= left + width,
                        count + " 格时格 " + i + " 横向出板");
                check(y >= top && y + CuriosAreaLayout.SLOT <= top + height,
                        count + " 格时格 " + i + " 纵向出板");
            }
        }
    }

    private static void panelSize() {
        check(CuriosAreaLayout.width()
                        == CuriosAreaLayout.INSET * 2 + CuriosAreaLayout.columns() * CuriosAreaLayout.SLOT,
                "面板宽不等于内边 + 列数 × 格距");
        check(CuriosAreaLayout.height(CuriosAreaLayout.COLUMNS)
                        == CuriosAreaLayout.INSET * 2 + CuriosAreaLayout.SLOT + CuriosAreaLayout.BOTTOM_PAD,
                "一行面板高不等于上下内边 + 一格 + 底垫");
        check(CuriosAreaLayout.height(0) == CuriosAreaLayout.height(1),
                "空格与 1 格的面板高应相同");
    }

    /**
     * 位置口径对着主面板来核：顶边对齐原合成区、左缘在副手格底右边（不压副手）、
     * 右缘与主面板右缘齐平；10 格（3 行）落在主框可见高度内，行数增加时往下长。
     */
    private static void craftingArea() {
        check(CuriosAreaLayout.dockedX() > CuriosAreaLayout.OFFHAND_CELL_X + CuriosAreaLayout.SLOT,
                "功能区左缘压住副手格底");
        check(CuriosAreaLayout.dockedX() == CraftingBlockLayout.SOURCE_X,
                "功能区左缘 " + CuriosAreaLayout.dockedX()
                        + " 与原合成区左边界 " + CraftingBlockLayout.SOURCE_X + " 不齐");
        // 原版物品栏面板宽 176：功能区右缘不能伸出面板。
        check(CuriosAreaLayout.dockedX() + CuriosAreaLayout.width() == 176,
                "功能区右缘 " + (CuriosAreaLayout.dockedX() + CuriosAreaLayout.width())
                        + " 与主面板右缘 176 不齐");
        check(CuriosAreaLayout.top() == CraftingBlockLayout.SOURCE_Y,
                "功能区顶边 " + CuriosAreaLayout.top()
                        + " 与原合成区顶边 " + CraftingBlockLayout.SOURCE_Y + " 不齐");

        // 10 格 = 3 行：底边仍在主框可见高度（截线 83 + 4px 外框）以内。
        int bottom = CuriosAreaLayout.top() + CuriosAreaLayout.height(10);
        check(bottom <= 83 + CuriosAreaLayout.EDGE,
                "3 行时功能区底边 " + bottom + " 越过主框底边");
        check(CuriosAreaLayout.top() + CuriosAreaLayout.height(14) == bottom + CuriosAreaLayout.SLOT,
                "行数增加时功能区没有往下生长");
    }

    /**
     * 渲染与点击共用 {@link CuriosAreaLayout#cellRect}：给出面板矩形就能拿到每一格的屏上矩形，
     * 不允许两处各推一份坐标。
     */
    private static void cellRectMapping() {
        UiRect area = new UiRect(100, 50, CuriosAreaLayout.width(), CuriosAreaLayout.height(9));
        for (int i = 0; i < 9; i++) {
            UiRect rect = CuriosAreaLayout.cellRect(area, i);
            check(rect.equals(new UiRect(
                            CuriosAreaLayout.cellX(area.x(), CuriosAreaLayout.column(i)),
                            CuriosAreaLayout.cellY(area.y(), CuriosAreaLayout.row(i)),
                            CuriosAreaLayout.SLOT, CuriosAreaLayout.SLOT)),
                    "格 " + i + " 的矩形与行列换算不一致: " + rect);
            check(area.contains(rect.x(), rect.y())
                            && area.contains(rect.x() + CuriosAreaLayout.SLOT - 1,
                                    rect.y() + CuriosAreaLayout.SLOT - 1),
                    "格 " + i + " 的矩形 " + rect + " 出了面板 " + area);
        }
        check(CuriosAreaLayout.cellRect(area, 1)
                        .equals(new UiRect(100 + CuriosAreaLayout.INSET + CuriosAreaLayout.SLOT,
                                50 + CuriosAreaLayout.INSET,
                                CuriosAreaLayout.SLOT, CuriosAreaLayout.SLOT)),
                "第 1 格的矩形应为内边 + 一个格距");
    }

    /**
     * 功能区声明为 BODY 面板，与主外框（FRAME）在任意合法格数下都并成一组：
     * 板心在框内 → 内嵌合并；合并后主框宽度不变，高度按功能区溢出的部分生长。
     */
    private static void mergesWithMainFrame() {
        Panel frame = Panel.frame(new UiRect(0, 0, 176, 87), Panel.DOCKED);
        for (int count = 1; count <= CuriosAreaLayout.COLUMNS * 5; count++) {
            int top = CuriosAreaLayout.top();
            Panel area = Panel.body(new UiRect(
                            CuriosAreaLayout.dockedX(), top,
                            CuriosAreaLayout.width(), CuriosAreaLayout.height(count)),
                    Panel.FLOATING, List.of());
            List<PanelMerge.Group> groups = PanelMerge.merge(List.of(frame, area));
            check(groups.size() == 1, count + " 格时功能区没和主外框合并，实际 " + groups);
            UiRect bounds = groups.get(0).bounds();
            check(bounds.x() == 0 && bounds.width() == 176,
                    count + " 格时主框被功能区撑宽: " + bounds);
            check(bounds.y() == 0
                            && bounds.height() == Math.max(87, top + CuriosAreaLayout.height(count)),
                    count + " 格时主框高度应为并包围盒（超出 87 就往下长），实际 " + bounds);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }
}
