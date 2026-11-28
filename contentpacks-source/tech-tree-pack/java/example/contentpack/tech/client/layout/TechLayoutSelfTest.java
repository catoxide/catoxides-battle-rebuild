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
        tests.put("solve-min-aggregates-width", TechLayoutSelfTest::testSolveMinAggregatesWidth);
        tests.put("solve-min-aggregates-height", TechLayoutSelfTest::testSolveMinAggregatesHeight);
        tests.put("writer-roundtrip", TechLayoutSelfTest::testWriterRoundTrip);
        tests.put("edits-size-path", TechLayoutSelfTest::testEditsSizePath);
        tests.put("edits-collapse-path", TechLayoutSelfTest::testEditsCollapsePath);
        tests.put("edits-swap-siblings", TechLayoutSelfTest::testEditsSwapSiblings);
        tests.put("edits-swap-columns", TechLayoutSelfTest::testEditsSwapColumns);
        tests.put("edits-swap-invalid", TechLayoutSelfTest::testEditsSwapInvalid);
        tests.put("edits-divider-modes", TechLayoutSelfTest::testDividerModes);
        tests.put("edits-boundary-cumulative", TechLayoutSelfTest::testResizeBoundaryCumulative);
        tests.put("edits-boundary-keeps-auto", TechLayoutSelfTest::testResizeBoundaryKeepsAuto);
        tests.put("edits-boundary-auto-flex", TechLayoutSelfTest::testResizeBoundaryAutoFlex);
        return tests;
    }

    // ==================== 校验器 ====================

    private static void testCatalog() {
        require(TechLayoutLoader.PANEL_MIN.keySet().equals(Set.of(
                        "tabs", "canvas", "research", "target", "progress", "inventory", "delivery")),
                "known panel ids changed: " + TechLayoutLoader.PANEL_MIN.keySet());
        require(TechLayoutLoader.AUTO_RULES.equals(Set.of("inventory-rows", "visible-research")),
                "known auto rules changed: " + TechLayoutLoader.AUTO_RULES);
        require(TechLayoutLoader.panelMinWidth("inventory") == 166,
                "inventory width minimum changed: " + TechLayoutLoader.panelMinWidth("inventory"));
        require(TechLayoutLoader.panelMinHeight("inventory") == 54,
                "inventory height minimum changed: " + TechLayoutLoader.panelMinHeight("inventory"));
        require(TechLayoutLoader.panelMinWidth("canvas") == 96,
                "panels without a width override must fall back to PANEL_MIN");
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
        // 声明 20、内容只要 10：聚合后 20 ≤ 24，折叠反而比展开还占地方 → 拒绝
        rejects(tree("{\"kind\":\"row\",\"min\":20,\"collapsedSize\":24,\"collapsible\":true,"
                + "\"children\":[{\"panel\":\"tabs\",\"size\":{\"fixed\":10},\"min\":10}]}"),
                "collapsedSize");
        // 声明 20 但画布内容需要 96：以聚合值 96 为准，24 < 96 ⇒ 折叠省空间，应通过
        TechLayoutLoader.Result ok = TechLayoutLoader.parse(parseJson(tree(
                "{\"kind\":\"row\",\"min\":20,\"collapsedSize\":24,"
                        + "\"collapsible\":true,\"children\":[{\"panel\":\"canvas\"}]}")));
        require(ok.ok(), "declared min below collapsedSize is fine when content needs more: "
                + ok.problems());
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
        // 这里只测 auto 取值：把物品栏的 166 宽硬要求压到 10，避免宽度下限盖过 90。
        LayoutSolver.Solved solved = solve(tree("{\"kind\":\"row\",\"children\":["
                + "{\"panel\":\"inventory\",\"minWidth\":10,\"size\":{\"auto\":\"inventory-rows\"}},"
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

    private static void testSolveMinAggregatesWidth() {
        LayoutNode inventory = LayoutNode.panel(TechLayoutLoader.PANEL_INVENTORY,
                LayoutSize.flex(1), 166, 54);
        LayoutNode inner = LayoutNode.container(LayoutNode.Kind.COLUMN,
                LayoutSize.flex(1), 0, false, false, 0, List.of(inventory));
        // 列声明宽度 100，但子节点聚合需要 166：以 166 为准
        LayoutNode left = LayoutNode.container(LayoutNode.Kind.COLUMN,
                LayoutSize.fixed(100), 0, false, false, 0, List.of(inner));
        LayoutNode right = LayoutNode.panel(TechLayoutLoader.PANEL_CANVAS,
                LayoutSize.flex(1), 96);
        LayoutSolver.Solved solved = solveTree(LayoutNode.container(LayoutNode.Kind.ROW,
                LayoutSize.FLEX_ONE, 0, false, false, 0, List.of(left, right)), 400, 200);
        expectRect(solved.children().get(0).rect(), 0, 0, 166, 200);
        expectRect(solved.children().get(1).rect(), 166, 0, 234, 200);
    }

    private static void testSolveMinAggregatesHeight() {
        LayoutNode inventory = LayoutNode.panel(TechLayoutLoader.PANEL_INVENTORY,
                LayoutSize.flex(1), 166, 54);
        LayoutNode inner = LayoutNode.container(LayoutNode.Kind.ROW,
                LayoutSize.fixed(20), 0, false, false, 0, List.of(inventory));
        LayoutNode canvas = LayoutNode.panel(TechLayoutLoader.PANEL_CANVAS,
                LayoutSize.flex(1), 96);
        // 行声明高度 20，但子节点聚合需要 54：竖直分栏里以 54 为准
        LayoutSolver.Solved solved = solveTree(LayoutNode.container(LayoutNode.Kind.COLUMN,
                LayoutSize.FLEX_ONE, 0, false, false, 0, List.of(inner, canvas)), 300, 260);
        expectRect(solved.children().get(0).rect(), 0, 0, 300, 54);
        expectRect(solved.children().get(1).rect(), 0, 54, 300, 206);
    }

    // ==================== 写回与编辑 ====================

    private static void testWriterRoundTrip() {
        LayoutNode original = TechLayoutLoader.defaults();
        TechLayoutLoader.Result parsed = TechLayoutLoader.parse(
                parseJson(TechLayoutWriter.toJson(original)));
        require(parsed.ok(), "writer output must parse: " + parsed.problems());

        List<String> warnings = new ArrayList<>();
        LayoutSolver.Solved before = LayoutSolver.solve(original, 640, 480, rule -> 90, warnings::add);
        LayoutSolver.Solved after = LayoutSolver.solve(parsed.root(), 640, 480, rule -> 90, warnings::add);
        require(warnings.isEmpty(), "round-trip solve must not warn: " + warnings);

        List<LayoutSolver.Solved> beforeLeaves = new ArrayList<>();
        List<LayoutSolver.Solved> afterLeaves = new ArrayList<>();
        before.collectLeaves(beforeLeaves);
        after.collectLeaves(afterLeaves);
        require(beforeLeaves.size() == afterLeaves.size(),
                "leaf count changed: " + beforeLeaves.size() + " -> " + afterLeaves.size());
        for (int i = 0; i < beforeLeaves.size(); i++) {
            com.catoxide.catoxidesbattlerebuild.core.ui.UiRect expected = beforeLeaves.get(i).rect();
            require(beforeLeaves.get(i).panel().equals(afterLeaves.get(i).panel()),
                    "leaf order changed at " + i);
            expectRect(afterLeaves.get(i).rect(),
                    expected.x(), expected.y(), expected.width(), expected.height());
        }
    }

    private static void testEditsSizePath() {
        LayoutNode root = TechLayoutLoader.defaults();
        LayoutNode edited = TechLayoutEdits.replace(root, new int[]{1},
                node -> node.withSize(LayoutSize.fixed(180)));
        require(root.children().get(1).size().value() == 188,
                "edit must not mutate the source tree");

        LayoutSolver.Solved solved = solveTree(edited, 400, 300);
        expectRect(solved.children().get(1).rect(), 220, 0, 180, 300);

        LayoutNode canvasFixed = TechLayoutEdits.replace(root, new int[]{0, 1},
                node -> node.withSize(LayoutSize.fixed(100)));
        LayoutSolver.Solved left = solveTree(canvasFixed, 400, 300).children().get(0);
        expectRect(left.children().get(1).rect(), 0, 26, 212, 100);
        expectRect(left.children().get(2).rect(), 0, 126, 212, 62);
    }

    private static void testEditsCollapsePath() {
        LayoutNode root = TechLayoutLoader.defaults();
        LayoutNode collapsed = TechLayoutEdits.replace(root, new int[]{1},
                node -> node.withCollapsed(true));

        List<String> warnings = new ArrayList<>();
        LayoutSolver.Solved solved = LayoutSolver.solve(collapsed, 500, 300, rule -> 90, warnings::add);
        require(warnings.isEmpty(), "collapsed layout must solve without warnings: " + warnings);
        LayoutSolver.Solved right = solved.children().get(1);
        expectRect(right.rect(), 476, 0, 24, 300);
        require(right.children().isEmpty(), "collapsed node must not solve children");

        TechLayoutLoader.Result parsed = TechLayoutLoader.parse(
                parseJson(TechLayoutWriter.toJson(collapsed)));
        require(parsed.ok(), "collapsed layout must round-trip: " + parsed.problems());
        LayoutNode rightNode = parsed.root().children().get(1);
        require(rightNode.collapsible() && rightNode.collapsed(),
                "collapsed flag must survive write/parse");
    }

    private static void testEditsSwapSiblings() {
        LayoutNode root = TechLayoutLoader.defaults();
        LayoutNode swapped = TechLayoutEdits.swapPanels(root, "canvas", "research");
        require(swapped != null, "canvas/research must be swappable siblings");
        require(root.children().get(0).children().get(1).panel().equals("canvas"),
                "swap must not mutate the source tree");

        LayoutSolver.Solved left = solveTree(swapped, 400, 300).children().get(0);
        require(left.children().get(1).panel().equals("research"), "research must move up");
        require(left.children().get(2).panel().equals("canvas"), "canvas must move down");
        expectRect(left.children().get(1).rect(), 0, 26, 212, 62);
        expectRect(left.children().get(2).rect(), 0, 88, 212, 212);
    }

    private static void testEditsSwapColumns() {
        LayoutNode root = TechLayoutLoader.defaults();
        LayoutNode swapped = TechLayoutEdits.swapPanels(root, "tabs", "inventory");
        require(swapped != null, "panels in different columns must swap the whole columns");
        require(swapped.children().get(0).collapsible(),
                "the sidebar (with its fixed width) must stay one node and move left");

        LayoutSolver.Solved solved = solveTree(swapped, 400, 300);
        expectRect(solved.children().get(0).rect(), 0, 0, 188, 300);
        expectRect(solved.children().get(1).rect(), 188, 0, 212, 300);
        expectRect(solved.children().get(1).children().get(0).rect(), 188, 0, 212, 26);
    }

    private static void testEditsSwapInvalid() {
        LayoutNode root = TechLayoutLoader.defaults();
        require(TechLayoutEdits.swapPanels(root, "canvas", "canvas") == null,
                "same panel must be rejected");
        require(TechLayoutEdits.swapPanels(root, "canvas", "nope") == null,
                "unknown panel must be rejected");
        LayoutNode leaf = LayoutNode.panel("only", LayoutSize.flex(1), 0, 0);
        require(TechLayoutEdits.swapPanels(leaf, "only", "only") == null,
                "leaf root has nothing to swap");
    }

    /** 邻座可定长就只写邻座；两侧都是弹性尺寸时按谁兜底决定写几侧。 */
    private static void testDividerModes() {
        LayoutNode fixedLead = LayoutNode.panel("target", LayoutSize.fixed(26), 26);
        LayoutNode fixedTrail = LayoutNode.panel("delivery", LayoutSize.fixed(30), 30);
        LayoutNode ratioLead = LayoutNode.panel("tabs", LayoutSize.ratio(0.25), 22);
        LayoutNode flex = LayoutNode.panel("progress", LayoutSize.flex(1), 46);
        LayoutNode auto = LayoutNode.panel("inventory", LayoutSize.auto("inventory-rows"), 54);
        require(TechLayoutEdits.dividerMode(fixedLead, fixedTrail)
                        == TechLayoutEdits.DividerMode.BOTH_FIXED,
                "two fixed panels must both be writable");
        require(TechLayoutEdits.dividerMode(fixedLead, flex)
                        == TechLayoutEdits.DividerMode.LEAD_FIXED,
                "fixed lead / flex trail must only write the lead");
        require(TechLayoutEdits.dividerMode(fixedLead, auto)
                        == TechLayoutEdits.DividerMode.LEAD_FIXED,
                "fixed lead / auto trail must only write the lead (auto keeps its rule)");
        require(TechLayoutEdits.dividerMode(auto, fixedTrail)
                        == TechLayoutEdits.DividerMode.TRAIL_FIXED,
                "auto lead / fixed trail must only write the trail");
        require(TechLayoutEdits.dividerMode(flex, fixedTrail)
                        == TechLayoutEdits.DividerMode.TRAIL_FIXED,
                "flex lead / fixed trail must only write the trail");
        require(TechLayoutEdits.dividerMode(ratioLead, flex)
                        == TechLayoutEdits.DividerMode.LEAD_FIXED,
                "ratio lead / flex trail must only write the lead");
        require(TechLayoutEdits.dividerMode(flex, ratioLead)
                        == TechLayoutEdits.DividerMode.TRAIL_FIXED,
                "flex lead / ratio trail must only write the trail");

        // 两侧都不定长：线要能拖，否则 auto/flex 的边界整条消失（物品栏下沿的回归现场）
        require(TechLayoutEdits.dividerMode(auto, flex)
                        == TechLayoutEdits.DividerMode.LEAD_FIXED,
                "auto lead / flex trail must pin the auto side and let flex absorb the rest");
        require(TechLayoutEdits.dividerMode(flex, auto)
                        == TechLayoutEdits.DividerMode.BOTH_FIXED,
                "flex lead / auto trail must pin both: pinning the flex alone leaves the column short");
        require(TechLayoutEdits.dividerMode(auto, auto)
                        == TechLayoutEdits.DividerMode.BOTH_FIXED,
                "auto/auto has no flex to absorb the rest, so both sides must be pinned");
        require(TechLayoutEdits.dividerMode(flex, flex)
                        == TechLayoutEdits.DividerMode.LEAD_FIXED,
                "flex/flex pins the lead, the trail keeps absorbing the remainder");
    }

    /**
     * 分栏线偏移是父容器起的累计值：第三个面板的下边缘不是第三个面板自己的长度。
     *
     * <p>回归现场：target 90 / progress flex / inventory 119 / delivery 122，高 400。
     * 旧实现把累计值 300 写进 inventory 的高度，父容器超订，求解器把上面几块一起压到 min。
     */
    private static void testResizeBoundaryCumulative() {
        LayoutNode root = rootOf("{\"kind\":\"column\",\"children\":["
                + "{\"panel\":\"target\",\"size\":{\"fixed\":90},\"min\":26},"
                + "{\"panel\":\"progress\",\"size\":{\"flex\":1},\"min\":46},"
                + "{\"panel\":\"inventory\",\"size\":{\"fixed\":119},\"minWidth\":166,\"minHeight\":54},"
                + "{\"panel\":\"delivery\",\"size\":{\"fixed\":122},\"min\":30}]}");

        LayoutSolver.Solved before = solveTree(root, 300, 400);
        expectRect(before.find("target").rect(), 0, 0, 300, 90);
        expectRect(before.find("progress").rect(), 0, 90, 300, 69);
        expectRect(before.find("inventory").rect(), 0, 159, 300, 119);
        expectRect(before.find("delivery").rect(), 0, 278, 300, 122);

        // 点在当前边界上（不拖动）不改树：点一下不该落盘
        require(TechLayoutEdits.resizeBoundary(root, new int[0], 2, 159, 400, 278, 54, 30) == root,
                "clicking the current boundary must not produce a new tree");

        // 拖到 300：只改这一对，上面的 target 仍是 90、flex 的 progress 仍吃剩余
        LayoutNode edited = TechLayoutEdits.resizeBoundary(root, new int[0], 2, 159, 400, 300, 54, 30);
        require(edited != root, "drag must produce a new tree");
        require(root.children().get(2).size().value() == 119, "edit must not mutate the source tree");

        List<String> warnings = new ArrayList<>();
        LayoutSolver.Solved after = LayoutSolver.solve(edited, 300, 400, rule -> 0, warnings::add);
        require(warnings.isEmpty(), "corrected drag must not overflow: " + warnings);
        expectRect(after.find("target").rect(), 0, 0, 300, 90);
        expectRect(after.find("progress").rect(), 0, 90, 300, 69);
        expectRect(after.find("inventory").rect(), 0, 159, 300, 141);
        expectRect(after.find("delivery").rect(), 0, 300, 300, 100);
    }

    /** 拖 auto 相邻的线不能把 auto 冻成 fixed：物品栏还要按解锁行数继续热申报。 */
    private static void testResizeBoundaryKeepsAuto() {
        LayoutNode root = TechLayoutLoader.defaults();
        LayoutSolver.Solved before = solveTree(root, 400, 600);
        LayoutSolver.Solved inventory = before.find("inventory");
        expectRect(inventory.rect(), 212, 480, 188, 90);
        expectRect(before.find("delivery").rect(), 212, 570, 188, 30);

        // 右列第 2 条线：inventory(auto) / delivery(fixed)，只能改 delivery；上界 570 由 delivery 的 30 抬住
        LayoutNode edited = TechLayoutEdits.resizeBoundary(root, new int[]{1}, 2,
                480, 600, 540, 54, 30);
        require(edited != root, "divider with one fixed side must still be draggable");
        LayoutNode inventoryNode = edited.children().get(1).children().get(2);
        require(inventoryNode.size().kind() == LayoutSize.Kind.AUTO
                        && "inventory-rows".equals(inventoryNode.size().rule()),
                "auto inventory must keep its rule after a neighbor drag: " + inventoryNode.size());
        require(edited.children().get(1).children().get(3).size().value() == 60,
                "delivery must take the new size");

        // 解锁行数变化后，auto 高度跟着变（同一个拖动结果，只换规则取值）
        List<String> warnings = new ArrayList<>();
        LayoutSolver.Solved after = LayoutSolver.solve(edited, 400, 600, rule -> 120, warnings::add);
        require(warnings.isEmpty(), "layout must solve without warnings: " + warnings);
        expectRect(after.find("inventory").rect(), 212, 420, 188, 120);
        expectRect(after.find("progress").rect(), 212, 26, 188, 394);
        expectRect(after.find("delivery").rect(), 212, 540, 188, 60);

        // 对立面：progress(flex) / inventory(auto)。只写 auto 一侧，flex 会把剩余吃掉、
        // 边界黏在原地；只写 flex 一侧，整列没有 flex 兜底，delivery 会悬空。所以两侧一起定长。
        LayoutNode pinned = TechLayoutEdits.resizeBoundary(root, new int[]{1}, 1,
                26, 570, 200, 46, 54);
        require(pinned != root, "flex/auto divider must be draggable");
        LayoutNode progressNode = pinned.children().get(1).children().get(1);
        LayoutNode pinnedInventory = pinned.children().get(1).children().get(2);
        require(progressNode.size().kind() == LayoutSize.Kind.FIXED
                        && progressNode.size().value() == 174,
                "flex lead must be pinned once its boundary is dragged: " + progressNode.size());
        require(pinnedInventory.size().kind() == LayoutSize.Kind.FIXED
                        && pinnedInventory.size().value() == 370,
                "auto trail must be pinned too (no flex left to absorb): " + pinnedInventory.size());

        LayoutSolver.Solved pinnedSolved = solveTree(pinned, 400, 600);
        expectRect(pinnedSolved.find("target").rect(), 212, 0, 188, 26);
        expectRect(pinnedSolved.find("progress").rect(), 212, 26, 188, 174);
        expectRect(pinnedSolved.find("inventory").rect(), 212, 200, 188, 370);
        expectRect(pinnedSolved.find("delivery").rect(), 212, 570, 188, 30);
    }

    /**
     * 回归现场：物品栏 auto 紧贴 progress flex（用户存盘的右列顺序）。
     *
     * <p>旧实现把这条线判成「没有可写的一侧」，线根本不生成，物品栏下沿永远选不中。
     * 现在写 auto 的一侧并转 fixed，flex 继续吃剩余，整列仍是满的。
     */
    private static void testResizeBoundaryAutoFlex() {
        LayoutNode root = rootOf("{\"kind\":\"column\",\"children\":["
                + "{\"panel\":\"delivery\",\"size\":{\"fixed\":77},\"min\":30},"
                + "{\"panel\":\"inventory\",\"size\":{\"auto\":\"inventory-rows\"},"
                + "\"minWidth\":166,\"minHeight\":54},"
                + "{\"panel\":\"progress\",\"size\":{\"flex\":1},\"min\":46},"
                + "{\"panel\":\"target\",\"size\":{\"fixed\":59},\"min\":26}]}");

        LayoutSolver.Solved before = solveTree(root, 400, 600);
        expectRect(before.find("delivery").rect(), 0, 0, 400, 77);
        expectRect(before.find("inventory").rect(), 0, 77, 400, 90);
        expectRect(before.find("progress").rect(), 0, 167, 400, 374);
        expectRect(before.find("target").rect(), 0, 541, 400, 59);

        LayoutNode edited = TechLayoutEdits.resizeBoundary(root, new int[0], 1,
                77, 541, 300, 54, 46);
        require(edited != root, "inventory/progress boundary must be draggable");
        LayoutNode inventoryNode = edited.children().get(1);
        LayoutNode progressNode = edited.children().get(2);
        require(inventoryNode.size().kind() == LayoutSize.Kind.FIXED
                        && inventoryNode.size().value() == 223,
                "dragged auto side must become fixed at the dragged size: " + inventoryNode.size());
        require(progressNode.size().kind() == LayoutSize.Kind.FLEX,
                "flex must keep absorbing the rest: " + progressNode.size());
        require(root.children().get(1).size().kind() == LayoutSize.Kind.AUTO,
                "edit must not mutate the source tree");

        LayoutSolver.Solved after = solveTree(edited, 400, 600);
        expectRect(after.find("delivery").rect(), 0, 0, 400, 77);
        expectRect(after.find("inventory").rect(), 0, 77, 400, 223);
        expectRect(after.find("progress").rect(), 0, 300, 400, 241);
        expectRect(after.find("target").rect(), 0, 541, 400, 59);
    }

    // ==================== 工具 ====================

    private static LayoutSolver.Solved solveTree(LayoutNode root, int width, int height) {
        List<String> warnings = new ArrayList<>();
        LayoutSolver.Solved solved = LayoutSolver.solve(root, width, height, rule -> 90, warnings::add);
        require(warnings.isEmpty(), "layout must solve without warnings: " + warnings);
        return solved;
    }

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

    private static LayoutNode rootOf(String rootJson) {
        TechLayoutLoader.Result result = TechLayoutLoader.parse(parseJson(tree(rootJson)));
        require(result.ok(), "layout must parse: " + result.problems());
        return result.root();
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
