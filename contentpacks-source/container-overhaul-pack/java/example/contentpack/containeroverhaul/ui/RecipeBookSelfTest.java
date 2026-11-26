package example.contentpack.containeroverhaul.ui;

import com.catoxide.catoxidesbattlerebuild.util.LogManager;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 小绿书几何的自检：注入的「组件屏幕尺寸」必须让原版两条公式反解回目标左上角。
 *
 * <p>反解错的表现是书整体偏一段（窄屏时多半是那 86px 没去掉），游戏里不好一眼看出来。
 * 失败用 ERROR 记，由 {@code scripts/validate-game.ps1} 当成 FAIL 抓出来。
 */
public final class RecipeBookSelfTest {

    private static final String TAG = "RecipeBook";

    /** 原版 {@code InventoryScreen} 判窄屏的门槛（写在测试里，独立于被测代码）。 */
    private static final int VANILLA_NARROW = 379;
    /** 原版 {@code RecipeBookComponent} 的宽屏水平偏移。 */
    private static final int VANILLA_OFFSET_X = 86;

    private RecipeBookSelfTest() {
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
            LogManager.serverInfo(TAG, "小绿书自检通过（%d 项）", passed);
        } else {
            LogManager.serverError(TAG, "小绿书自检 %d 项失败 / 共 %d 项", failed, passed + failed);
        }
    }

    private static Map<String, Runnable> tests() {
        Map<String, Runnable> tests = new LinkedHashMap<>();
        tests.put("尺寸固定 147×166", RecipeBookSelfTest::fixedSize);
        tests.put("位置反解", RecipeBookSelfTest::roundTrip);
        tests.put("默认位置", RecipeBookSelfTest::defaults);
        return tests;
    }

    private static void fixedSize() {
        check(RecipeBookLayout.WIDTH == 147 && RecipeBookLayout.HEIGHT == 166,
                "书尺寸被改成了 " + RecipeBookLayout.WIDTH + "×" + RecipeBookLayout.HEIGHT);
        check(RecipeBookLayout.narrow(VANILLA_NARROW - 1)
                        && !RecipeBookLayout.narrow(VANILLA_NARROW),
                "窄屏门槛与 " + VANILLA_NARROW + " 不一致");
    }

    /**
     * 原版公式：{@code x = (width - 147) / 2 - xOffset}、{@code y = (height - 166) / 2}，
     * 宽屏 {@code xOffset = 86}、窄屏 0。注入值反解后必须回到原坐标。
     */
    private static void roundTrip() {
        int[] widths = {300, VANILLA_NARROW - 1, VANILLA_NARROW, 427, 640, 854};
        int[] xs = {0, 19, 125, 300};
        for (int screenWidth : widths) {
            int xOffset = screenWidth < VANILLA_NARROW ? 0 : VANILLA_OFFSET_X;
            for (int x : xs) {
                int componentWidth = RecipeBookLayout.componentWidth(x, screenWidth);
                check((componentWidth - RecipeBookLayout.WIDTH) / 2 - xOffset == x,
                        "水平反解失败: screen=" + screenWidth + " x=" + x + " -> " + componentWidth);
            }
        }
        for (int y : new int[]{0, 37, 120}) {
            int componentHeight = RecipeBookLayout.componentHeight(y);
            check((componentHeight - RecipeBookLayout.HEIGHT) / 2 == y,
                    "竖直反解失败: y=" + y + " -> " + componentHeight);
        }
    }

    private static void defaults() {
        check(RecipeBookLayout.defaultX(125) == 125 - RecipeBookLayout.WIDTH - RecipeBookLayout.PANEL_GAP,
                "默认 x 不是面板左缘外 " + RecipeBookLayout.PANEL_GAP + "px");
        check(RecipeBookLayout.defaultX(125) + RecipeBookLayout.WIDTH
                        == 125 - RecipeBookLayout.PANEL_GAP,
                "默认位置压住了主面板左缘");
        check(RecipeBookLayout.defaultY(240) == (240 - RecipeBookLayout.HEIGHT) / 2,
                "默认 y 不是屏幕竖直居中");
        check(RecipeBookLayout.defaultY(240) == 37, "240 高屏幕上的默认 y 应为 37");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }
}
