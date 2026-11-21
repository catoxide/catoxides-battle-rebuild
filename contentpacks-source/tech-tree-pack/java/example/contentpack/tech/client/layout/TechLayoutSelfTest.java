package example.contentpack.tech.client.layout;

import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 分栏引擎的启动自检：布局文件校验口径 + rect 求解。
 *
 * <p>全是纯逻辑，进离线 harness 也进启动自检。期望值都是手算的固定数，不拿布局文件反推，
 * 否则算错时「文件与引擎一起错」仍然会过。
 */
public final class TechLayoutSelfTest {

    private static final String TAG = "TechLayout";

    private TechLayoutSelfTest() {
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
                LogManager.clientError(TAG, "layout self-test FAIL '" + test.getKey() + "': " + error);
            }
        }
        if (failed > 0) {
            LogManager.clientError(TAG, "layout self-test FAILURES=" + failed + " passed=" + passed);
        } else {
            LogManager.clientInfo(TAG, "layout self-test passed=%d", passed);
        }
    }

    static Map<String, Runnable> tests() {
        Map<String, Runnable> tests = new LinkedHashMap<>();
        tests.put("catalog-complete", TechLayoutSelfTest::testCatalog);
        tests.put("default-resource", TechLayoutSelfTest::testDefaultResource);
        tests.put("schema-unknown", TechLayoutSelfTest::testSchemaUnknown);
        tests.put("kind-unknown", TechLayoutSelfTest::testKindUnknown);
        tests.put("children-empty", TechLayoutSelfTest::testChildrenEmpty);
        tests.put("panel-with-children", TechLayoutSelfTest::testPanelWithChildren);
        tests.put("panel-unknown", TechLayoutSelfTest::testPanelUnknown);
        tests.put("panel-duplicate", TechLayoutSelfTest::testPanelDuplicate);
        tests.put("size-multi", TechLayoutSelfTest::testSizeMulti);
        tests.put("size-ranges", TechLayoutSelfTest::testSizeRanges);
        tests.put("auto-rule-unknown", TechLayoutSelfTest::testAutoRuleUnknown);
        tests.put("collapse-min-invalid", TechLayoutSelfTest::testCollapseMinInvalid);
        tests.put("collapsed-without-collapsible", TechLayoutSelfTest::testCollapsedWithoutCollapsible);
        tests.put("ratio-over-one-warns", TechLayoutSelfTest::testRatioOverOneWarns);
        tests.put("solve-row-fixed-flex", TechLayoutSelfTest::testSolveRowFixedFlex);
        tests.put("solve-column-offsets", TechLayoutSelfTest::testSolveColumnOffsets);
        tests.put("solve-ratio", TechLayoutSelfTest::testSolveRatio);
        tests.put("solve-auto", TechLayoutSelfTest::testSolveAuto);
        tests.put("solve-auto-unknown", TechLayoutSelfTest::testSolveAutoUnknown);
        tests.put("solve-collapsed", TechLayoutSelfTest::testSolveCollapsed);
        tests.put("solve-overflow-auto-first", TechLayoutSelfTest::testSolveOverflowAutoFirst);
        tests.put("solve-overflow-fixed-min", TechLayoutSelfTest::testSolveOverflowFixedMin);
        tests.put("solve-irreducible-clamps", TechLayoutSelfTest::testSolveIrreducibleClamps);
        return tests;
    }

    // ==================== 校验器 ====================

    private static void testCatalog() {
        require(TechLayoutLoader.PANEL_MIN.keySet().equals(Set.of(
                        "tabs", "canvas", "research", "target", "progress", "inventory", "delivery")),
                "known panel ids changed: " + TechLayoutLoader.PANEL_MIN.keySet());
        require(TechLayoutLoader.AUTO_RULES.equals(Set.of("inventory-rows", "visible-research")),
                "known auto rules changed: " + TechLayoutLoader.AUTO_RULES);
    }

    private static void testDefaultResource() {
        JsonObject json = resource();
        TechLayoutLoader.Result result = TechLayoutLoader.parse(json);
        require(result.ok(), "packaged ui/layout.json must parse: " + result.problems());

        List<String> warnings = new ArrayList<>();
        LayoutSolver.Solved solved = LayoutSolver.solve(result.root(), 320, 240,
                rule -> "inventory-rows".equals(rule) ? 98 : -1, warnings::add);
        for (String panel : TechLayoutLoader.PANEL_MIN.keySet()) {
            LayoutSolver.Solved leaf = solved.find(panel);
            require(leaf != null, "default layout is missing panel " + panel);
            require(inside(leaf.rect(), 320, 240), "panel " + panel + " escapes viewport: " + leaf.rect());
        }
        require(warnings.isEmpty(), "default layout must solve without warnings: " + warnings);
    }

    private static void testSchemaUnknown() {
        rejects("{\"schemaVersion\":2,\"root\":{\"kind\":\"row\",\"children\":["
                + "{\"panel\":\"canvas\"}]}}", "schemaVersion");
        rejects("{\"root\":{\"kind\":\"row\",\"children\":[{\"panel\":\"canvas\"}]}}", "schemaVersion");
    }

    private static void testKindUnknown() {
        rejects(tree("{\"kind\":\"grid\",\"children\":[{\"panel\":\"canvas\"}]}"), "kind");
        rejects(tree("{\"children\":[{\"panel\":\"canvas\"}]}"), "kind");
    }

    private static void testChildrenEmpty() {
        rejects(tree("{\"kind\":\"row\",\"children\":[]}"), "children");
        rejects(tree("{\"kind\":\"row\"}"), "children");
    }

    private static void testPanelWithChildren() {
        rejects(tree("{\"kind\":\"row\",\"children\":["
                + "{\"panel\":\"canvas\",\"children\":[{\"panel\":\"tabs\"}]}]}"), "children");
        rejects(tree("{\"kind\":\"row\",\"children\":["
                + "{\"panel\":\"canvas\",\"kind\":\"row\"}]}"), "kind");
    }

    private static void testPanelUnknown() {
        rejects(tree("{\"kind\":\"row\",\"children\":[{\"panel\":\"map\"}]}"), "未知面板");
    }

    private static void testPanelDuplicate() {
        rejects(tree("{\"kind\":\"row\",\"children\":[{\"panel\":\"canvas\"},"
                + "{\"panel\":\"canvas\"}]}"), "重复");
    }

    private static void testSizeMulti() {
        rejects(tree("{\"kind\":\"row\",\"children\":["
                + "{\"panel\":\"canvas\",\"size\":{\"flex\":1,\"fixed\":10}}]}"), "size");
        rejects(tree("{\"kind\":\"row\",\"children\":["
                + "{\"panel\":\"canvas\",\"size\":{}}]}"), "size");
    }

    private static void testSizeRanges() {
        Map<String, String> cases = new LinkedHashMap<>();
        cases.put("{\"fixed\":-1}", "fixed");
        cases.put("{\"ratio\":0}", "ratio");
        cases.put("{\"ratio\":1.5}", "ratio");
        cases.put("{\"flex\":0}", "flex");
        cases.put("{\"flex\":-2}", "flex");
        for (Map.Entry<String, String> entry : cases.entrySet()) {
            rejects(tree("{\"kind\":\"row\",\"children\":["
                    + "{\"panel\":\"canvas\",\"size\":" + entry.getKey() + "}]}"), entry.getValue());
        }
    }

    private static void testAutoRuleUnknown() {
        rejects(tree("{\"kind\":\"row\",\"children\":["
                + "{\"panel\":\"inventory\",\"size\":{\"auto\":\"bag-size\"}}]}"), "auto");
    }

    private static void testCollapseMinInvalid() {
        rejects(tree("{\"kind\":\"row\",\"min\":20,\"collapsedSize\":24,"
                + "\"collapsible\":true,\"children\":[{\"panel\":\"canvas\"}]}"), "collapsedSize");
    }

    private static void testCollapsedWithoutCollapsible() {
        rejects(tree("{\"kind\":\"row\",\"min\":120,\"collapsed\":true,\"collapsedSize\":24,"
                + "\"children\":[{\"panel\":\"canvas\"}]}"), "collapsible");
    }

    private static void testRatioOverOneWarns() {
        List<String> warnings = new ArrayList<>();
        LayoutSolver.Solved solved = solve(tree("{\"kind\":\"row\",\"children\":["
                + "{\"panel\":\"tabs\",\"size\":{\"ratio\":0.7}},"
                + "{\"panel\":\"research\",\"size\":{\"ratio\":0.7}}]}"),
                100, 50, rule -> 0, warnings);
        require(!warnings.isEmpty(), "ratio sum > 1 must warn");
        require(solved.find("tabs").rect().width() == 30,
                "first ratio child shrinks to fit: " + solved.find("tabs").rect());
        require(solved.find("research").rect().width() == 70,
                "second ratio child keeps its size: " + solved.find("research").rect());
    }

    // ==================== 求解 ====================

    private static void testSolveRowFixedFlex() {
        LayoutSolver.Solved solved = solve(tree("{\"kind\":\"row\",\"children\":["
                + "{\"panel\":\"tabs\",\"size\":{\"fixed\":100}},"
                + "{\"panel\":\"canvas\",\"size\":{\"flex\":1}}]}"), 300, 50, rule -> 0);
        expectRect(solved.find("tabs").rect(), 0, 0, 100, 50);
        expectRect(solved.find("canvas").rect(), 100, 0, 200, 50);
    }

    private static void testSolveColumnOffsets() {
        LayoutSolver.Solved solved = solve(tree("{\"kind\":\"column\",\"children\":["
                + "{\"panel\":\"tabs\",\"size\":{\"fixed\":26}},"
                + "{\"panel\":\"canvas\",\"size\":{\"flex\":1}},"
                + "{\"panel\":\"research\",\"size\":{\"fixed\":62}}]}"), 200, 200, rule -> 0);
        expectRect(solved.find("tabs").rect(), 0, 0, 200, 26);
        expectRect(solved.find("canvas").rect(), 0, 26, 200, 112);
        expectRect(solved.find("research").rect(), 0, 138, 200, 62);
    }

    private static void testSolveRatio() {
        LayoutSolver.Solved solved = solve(tree("{\"kind\":\"row\",\"children\":["
                + "{\"panel\":\"canvas\",\"size\":{\"ratio\":0.25}},"
                + "{\"panel\":\"tabs\",\"size\":{\"flex\":1}}]}"), 400, 100, rule -> 0);
        expectRect(solved.find("canvas").rect(), 0, 0, 100, 100);
        expectRect(solved.find("tabs").rect(), 100, 0, 300, 100);
    }

    private static void testSolveAuto() {
        LayoutSolver.Solved solved = solve(tree("{\"kind\":\"row\",\"children\":["
                + "{\"panel\":\"inventory\",\"size\":{\"auto\":\"inventory-rows\"}},"
                + "{\"panel\":\"tabs\",\"size\":{\"flex\":1}}]}"), 300, 100,
                rule -> "inventory-rows".equals(rule) ? 90 : -1);
        expectRect(solved.find("inventory").rect(), 0, 0, 90, 100);
        expectRect(solved.find("tabs").rect(), 90, 0, 210, 100);
    }

    private static void testSolveAutoUnknown() {
        List<String> warnings = new ArrayList<>();
        LayoutSolver.Solved solved = solve(tree("{\"kind\":\"row\",\"children\":["
                + "{\"panel\":\"canvas\",\"size\":{\"auto\":\"visible-research\"}},"
                + "{\"panel\":\"tabs\",\"size\":{\"flex\":1}}]}"), 300, 100,
                rule -> -1, warnings);
        require(warnings.stream().anyMatch(message -> message.contains("auto 规则")),
                "unknown auto rule must warn: " + warnings);
        expectRect(solved.find("canvas").rect(), 0, 0, 96, 100);
        expectRect(solved.find("tabs").rect(), 96, 0, 204, 100);
    }

    private static void testSolveCollapsed() {
        LayoutSolver.Solved solved = solve(tree("{\"kind\":\"row\",\"children\":["
                + "{\"panel\":\"tabs\",\"size\":{\"flex\":1}},"
                + "{\"kind\":\"column\",\"size\":{\"fixed\":188},\"min\":120,"
                + "\"collapsible\":true,\"collapsed\":true,\"collapsedSize\":24,"
                + "\"children\":[{\"panel\":\"canvas\"}]}]}"), 500, 100, rule -> 0);
        expectRect(solved.find("tabs").rect(), 0, 0, 476, 100);
        LayoutSolver.Solved right = solved.children().get(1);
        expectRect(right.rect(), 476, 0, 24, 100);
        require(right.children().isEmpty(), "collapsed node must not solve children");
        require(right.find("canvas") == null, "collapsed node's panel must not be solved");
    }

    private static void testSolveOverflowAutoFirst() {
        List<String> warnings = new ArrayList<>();
        LayoutSolver.Solved solved = solve(tree("{\"kind\":\"row\",\"children\":["
                + "{\"panel\":\"canvas\",\"size\":{\"fixed\":80},\"min\":60},"
                + "{\"panel\":\"inventory\",\"size\":{\"auto\":\"inventory-rows\"},\"min\":10}]}"),
                100, 50, rule -> 40, warnings);
        require(!warnings.isEmpty(), "over-subscription must warn");
        expectRect(solved.find("canvas").rect(), 0, 0, 80, 50);
        expectRect(solved.find("inventory").rect(), 80, 0, 20, 50);
    }

    private static void testSolveOverflowFixedMin() {
        List<String> warnings = new ArrayList<>();
        LayoutSolver.Solved solved = solve(tree("{\"kind\":\"row\",\"children\":["
                + "{\"panel\":\"canvas\",\"size\":{\"fixed\":200},\"min\":120},"
                + "{\"panel\":\"tabs\",\"size\":{\"fixed\":100}}]}"), 150, 50, rule -> 0, warnings);
        require(!warnings.isEmpty(), "over-subscription must warn");
        expectRect(solved.find("canvas").rect(), 0, 0, 120, 50);
        expectRect(solved.find("tabs").rect(), 120, 0, 30, 50);
    }

    private static void testSolveIrreducibleClamps() {
        List<String> warnings = new ArrayList<>();
        LayoutSolver.Solved solved = solve(tree("{\"kind\":\"column\",\"children\":["
                + "{\"panel\":\"research\",\"size\":{\"fixed\":62}},"
                + "{\"panel\":\"canvas\",\"size\":{\"flex\":1},\"min\":96}]}"), 300, 120,
                rule -> 0, warnings);
        require(warnings.stream().anyMatch(message -> message.contains("截断")),
                "irreducible overflow must warn about truncation: " + warnings);
        expectRect(solved.find("research").rect(), 0, 0, 300, 62);
        expectRect(solved.find("canvas").rect(), 0, 62, 300, 58);
    }

    // ==================== 工具 ====================

    private static JsonObject resource() {
        try (InputStream in = TechLayoutSelfTest.class.getClassLoader()
                .getResourceAsStream("ui/layout.json")) {
            require(in != null, "ui/layout.json is missing from the pack classpath");
            JsonElement parsed = JsonParser.parseReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8));
            require(parsed.isJsonObject(), "ui/layout.json must be a JSON object");
            return parsed.getAsJsonObject();
        } catch (java.io.IOException e) {
            throw new AssertionError("cannot read ui/layout.json", e);
        }
    }

    private static String tree(String root) {
        return "{\"schemaVersion\":1,\"root\":" + root + "}";
    }

    private static void rejects(String json, String expectedFragment) {
        TechLayoutLoader.Result result = TechLayoutLoader.parse(parseJson(json));
        require(!result.ok(), "expected rejection (" + expectedFragment + "), got: " + json);
        require(result.problems().stream().anyMatch(p -> p.contains(expectedFragment)),
                "expected problem containing '" + expectedFragment + "', got " + result.problems());
    }

    private static LayoutSolver.Solved solve(String json, int width, int height,
                                             LayoutSolver.AutoSizes auto) {
        return solve(json, width, height, auto, null);
    }

    private static LayoutSolver.Solved solve(String json, int width, int height,
                                             LayoutSolver.AutoSizes auto, List<String> warnings) {
        TechLayoutLoader.Result result = TechLayoutLoader.parse(parseJson(json));
        require(result.ok(), "layout must parse: " + result.problems());
        List<String> sink = warnings == null ? new ArrayList<>() : warnings;
        return LayoutSolver.solve(result.root(), width, height, auto, sink::add);
    }

    private static JsonObject parseJson(String json) {
        JsonElement parsed = JsonParser.parseString(json);
        require(parsed.isJsonObject(), "test JSON must be an object");
        return parsed.getAsJsonObject();
    }

    private static boolean inside(com.catoxide.catoxidesbattlerebuild.core.ui.UiRect rect,
                                  int width, int height) {
        return rect.x() >= 0 && rect.y() >= 0
                && rect.x() + rect.width() <= width
                && rect.y() + rect.height() <= height;
    }

    private static void expectRect(com.catoxide.catoxidesbattlerebuild.core.ui.UiRect rect,
                                   int x, int y, int width, int height) {
        require(rect.x() == x && rect.y() == y
                        && rect.width() == width && rect.height() == height,
                "expected (" + x + "," + y + "," + width + "," + height + ") but was " + rect);
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
