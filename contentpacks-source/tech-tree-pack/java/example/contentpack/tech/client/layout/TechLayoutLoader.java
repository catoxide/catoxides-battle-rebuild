package example.contentpack.tech.client.layout;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 研究界面分栏布局文件的解析与校验。
 *
 * <p>文件只有描述作用：{@code schemaVersion} + {@code root} 树。解析出问题就整份拒绝
 * （{@link Result#ok()} 为 false），由 {@code TechLayoutStore} 保留上一份好布局并记 ERROR，
 * 不白屏、不半套生效。
 *
 * <p>校验口径（PLAN §5）：
 * <ul>
 *   <li>{@code schemaVersion} 必须是 {@link #SCHEMA_VERSION}；</li>
 *   <li>{@code kind} ∈ row|column，容器 {@code children} 非空，{@code panel} 只能出现在叶节点；</li>
 *   <li>{@code size} 四选一且数值在范围内，{@code auto} 的 rule 必须在 {@link #AUTO_RULES} 内；</li>
 *   <li>{@code min} 两轴同值，{@code minWidth}/{@code minHeight} 可按轴覆盖；缺省走面板
 *       catalog 的每轴最小值（容器 0）；</li>
 *   <li>可折叠节点沿「父容器主轴」的聚合最小尺寸必须大于 {@code collapsedSize}，否则折叠
 *       反而占更多地方（聚合口径见 {@link LayoutNode#requiredWidth()}）；</li>
 *   <li>同级 ratio 之和 / 总长超订不算坏文件，交给 {@link LayoutSolver} 收敛并 WARN。</li>
 * </ul>
 */
public final class TechLayoutLoader {

    public static final int SCHEMA_VERSION = 1;

    public static final String PANEL_TABS = "tabs";
    public static final String PANEL_CANVAS = "canvas";
    public static final String PANEL_RESEARCH = "research";
    public static final String PANEL_TARGET = "target";
    public static final String PANEL_PROGRESS = "progress";
    public static final String PANEL_INVENTORY = "inventory";
    public static final String PANEL_DELIVERY = "delivery";

    /** 已知面板及其缺省最小高度（px，也是宽度未单独声明时的回退）。也是「哪些 panel id 合法」的唯一清单。 */
    public static final Map<String, Integer> PANEL_MIN = Map.of(
            PANEL_TABS, 22,
            PANEL_CANVAS, 96,
            PANEL_RESEARCH, 62,
            PANEL_TARGET, 26,
            PANEL_PROGRESS, 46,
            PANEL_INVENTORY, 54,
            PANEL_DELIVERY, 30);

    /** 面板内容对宽度的硬要求；未列出的回退 {@link #PANEL_MIN}。物品栏 = 9×18 + 两侧 2px。 */
    public static final Map<String, Integer> PANEL_MIN_WIDTH = Map.of(
            PANEL_INVENTORY, 166);

    public static int panelMinWidth(String panel) {
        return PANEL_MIN_WIDTH.getOrDefault(panel, PANEL_MIN.getOrDefault(panel, 0));
    }

    public static int panelMinHeight(String panel) {
        return PANEL_MIN.getOrDefault(panel, 0);
    }

    /** 初版 auto 规则：解锁物品栏行数换算出的高度、可见研究项换算出的高度。 */
    public static final Set<String> AUTO_RULES = Set.of("inventory-rows", "visible-research");

    public record Result(LayoutNode root, List<String> problems) {

        public Result {
            problems = List.copyOf(problems);
        }

        public boolean ok() {
            return root != null && problems.isEmpty();
        }
    }

    private TechLayoutLoader() {
    }

    public static Result parse(JsonObject json) {
        List<String> problems = new ArrayList<>();
        int schema = readInt(json, "schemaVersion", -1, "root", problems);
        if (schema != SCHEMA_VERSION) {
            problems.add("schemaVersion 不支持: " + schema + "（应为 " + SCHEMA_VERSION + "）");
            return new Result(null, problems);
        }
        JsonElement rootElement = json.get("root");
        if (rootElement == null || !rootElement.isJsonObject()) {
            problems.add("缺少 root 对象");
            return new Result(null, problems);
        }

        LayoutNode root = parseNode(rootElement.getAsJsonObject(), "root", true,
                new HashSet<>(), problems);
        if (root == null) {
            return new Result(null, problems);
        }
        if (root.collapsible()) {
            int required = root.kind() == LayoutNode.Kind.ROW
                    ? root.requiredWidth() : root.requiredHeight();
            if (required <= root.collapsedSize()) {
                problems.add("root: collapsedSize (" + root.collapsedSize()
                        + ") 必须小于展开时沿主轴的最小尺寸 (" + required + ")");
            }
        }
        validateCollapse(root, "root", problems);
        if (!problems.isEmpty()) {
            return new Result(null, problems);
        }
        return new Result(root, problems);
    }

    /** 内置默认：与包内 {@code ui/layout.json} 同形；资源缺失/损坏时的兜底。 */
    public static LayoutNode defaults() {
        LayoutNode left = LayoutNode.container(LayoutNode.Kind.COLUMN, LayoutSize.flex(1), 0,
                false, false, 0, List.of(
                        panel(PANEL_TABS, LayoutSize.fixed(26)),
                        panel(PANEL_CANVAS, LayoutSize.flex(1)),
                        panel(PANEL_RESEARCH, LayoutSize.fixed(62))));

        // 右列宽度下限不在这里写：物品栏节点声明了 166 宽，聚合后右列自然窄不过它。
        LayoutNode right = LayoutNode.container(LayoutNode.Kind.COLUMN, LayoutSize.fixed(188), 0,
                true, false, 24, List.of(
                        panel(PANEL_TARGET, LayoutSize.fixed(26)),
                        panel(PANEL_PROGRESS, LayoutSize.FLEX_ONE),
                        panel(PANEL_INVENTORY, LayoutSize.auto("inventory-rows")),
                        panel(PANEL_DELIVERY, LayoutSize.fixed(30))));

        return LayoutNode.container(LayoutNode.Kind.ROW, LayoutSize.FLEX_ONE, 0,
                false, false, 0, List.of(left, right));
    }

    private static LayoutNode panel(String panel, LayoutSize size) {
        return LayoutNode.panel(panel, size, panelMinWidth(panel), panelMinHeight(panel));
    }

    // ==================== 节点 ====================

    private static LayoutNode parseNode(JsonObject json, String path, boolean root,
                                        Set<String> panels, List<String> problems) {
        JsonElement panelElement = json.get("panel");
        if (panelElement != null && !panelElement.isJsonNull()) {
            return parsePanel(json, panelElement, path, panels, problems);
        }

        String kindName = readString(json, "kind", path, problems);
        LayoutNode.Kind kind = switch (kindName == null ? "" : kindName) {
            case "row" -> LayoutNode.Kind.ROW;
            case "column" -> LayoutNode.Kind.COLUMN;
            default -> {
                problems.add(path + ": kind 必须是 row|column，实际是 " + kindName);
                yield null;
            }
        };

        JsonElement childrenElement = json.get("children");
        List<LayoutNode> children = new ArrayList<>();
        if (childrenElement == null || !childrenElement.isJsonArray()
                || childrenElement.getAsJsonArray().isEmpty()) {
            problems.add(path + ": 容器必须有非空 children 数组");
        } else {
            JsonArray array = childrenElement.getAsJsonArray();
            for (int i = 0; i < array.size(); i++) {
                JsonElement child = array.get(i);
                String childPath = path + "/child[" + i + "]";
                if (!child.isJsonObject()) {
                    problems.add(childPath + ": 必须是对象");
                    continue;
                }
                LayoutNode parsed = parseNode(child.getAsJsonObject(), childPath, false,
                        panels, problems);
                if (parsed != null) {
                    children.add(parsed);
                }
            }
        }

        LayoutSize size = parseSize(json.get("size"), path, problems);
        int[] minima = readMinima(json, path, 0, 0, problems);
        boolean collapsible = readBoolean(json, "collapsible", false, path, problems);
        boolean collapsed = readBoolean(json, "collapsed", false, path, problems);
        int collapsedSize = readInt(json, "collapsedSize", 0, path, problems);

        if (collapsed && !collapsible) {
            problems.add(path + ": collapsed=true 但没有 collapsible=true");
        }

        if (kind == null || children.isEmpty()) {
            return null;
        }
        return LayoutNode.container(kind, size, minima[0], minima[1],
                collapsible, collapsed, collapsedSize, children);
    }

    /** 折叠校验要等子树解析完：比较的是聚合后的主轴最小尺寸，不是节点上写的 min。 */
    private static void validateCollapse(LayoutNode node, String path, List<String> problems) {
        for (int i = 0; i < node.children().size(); i++) {
            LayoutNode child = node.children().get(i);
            String childPath = path + "/child[" + i + "]";
            if (child.collapsible()) {
                int required = node.kind() == LayoutNode.Kind.ROW
                        ? child.requiredWidth() : child.requiredHeight();
                if (required <= child.collapsedSize()) {
                    problems.add(childPath + ": collapsedSize (" + child.collapsedSize()
                            + ") 必须小于展开时沿主轴的最小尺寸 (" + required + ")");
                }
            }
            if (!child.isLeaf()) {
                validateCollapse(child, childPath, problems);
            }
        }
    }

    private static LayoutNode parsePanel(JsonObject json, JsonElement panelElement, String path,
                                         Set<String> panels, List<String> problems) {
        if (!panelElement.isJsonPrimitive() || !panelElement.getAsJsonPrimitive().isString()) {
            problems.add(path + ": panel 必须是字符串");
            return null;
        }
        String panel = panelElement.getAsString();
        if (!PANEL_MIN.containsKey(panel)) {
            problems.add(path + ": 未知面板 '" + panel + "'（已知: "
                    + String.join(", ", new LinkedHashSet<>(PANEL_MIN.keySet())) + "）");
        }
        if (!panels.add(panel)) {
            problems.add(path + ": 面板 '" + panel + "' 在树里重复出现");
        }
        if (json.has("kind")) {
            problems.add(path + ": 面板叶不能再声明 kind");
        }
        if (json.has("children")) {
            problems.add(path + ": 面板叶不能有 children");
        }
        if (json.has("collapsible") || json.has("collapsed") || json.has("collapsedSize")) {
            problems.add(path + ": 面板叶不能折叠（折叠只对容器生效）");
        }

        LayoutSize size = parseSize(json.get("size"), path, problems);
        int[] minima = readMinima(json, path, panelMinWidth(panel), panelMinHeight(panel), problems);
        return LayoutNode.panel(panel, size, minima[0], minima[1]);
    }

    /** 读 min / minWidth / minHeight：min 两轴同值，单轴键覆盖；负数记问题。 */
    private static int[] readMinima(JsonObject json, String path, int fallbackWidth,
                                    int fallbackHeight, List<String> problems) {
        JsonElement element = json.get("min");
        Integer scalar = element == null || element.isJsonNull()
                ? null : readInt(json, "min", 0, path, problems);
        int width = readInt(json, "minWidth", scalar == null ? fallbackWidth : scalar,
                path, problems);
        int height = readInt(json, "minHeight", scalar == null ? fallbackHeight : scalar,
                path, problems);
        if (width < 0 || height < 0) {
            problems.add(path + ": min/minWidth/minHeight 不能为负: " + width + "x" + height);
        }
        return new int[]{Math.max(0, width), Math.max(0, height)};
    }

    // ==================== size ====================

    private static LayoutSize parseSize(JsonElement element, String path, List<String> problems) {
        if (element == null || element.isJsonNull()) {
            return LayoutSize.FLEX_ONE;
        }
        if (!element.isJsonObject()) {
            problems.add(path + ": size 必须是对象");
            return LayoutSize.FLEX_ONE;
        }
        JsonObject json = element.getAsJsonObject();
        List<String> keys = new ArrayList<>();
        for (String key : List.of("fixed", "ratio", "flex", "auto")) {
            if (json.has(key)) {
                keys.add(key);
            }
        }
        if (keys.size() != 1) {
            problems.add(path + ": size 必须在 fixed|ratio|flex|auto 里恰好选一个，实际是 " + keys);
            return LayoutSize.FLEX_ONE;
        }
        String key = keys.get(0);
        JsonElement value = json.get(key);
        switch (key) {
            case "fixed" -> {
                double px = readDouble(value, path, "fixed", problems);
                if (px < 0) {
                    problems.add(path + ": fixed 不能为负: " + px);
                    px = 0;
                }
                return LayoutSize.fixed(px);
            }
            case "ratio" -> {
                double ratio = readDouble(value, path, "ratio", problems);
                if (!(ratio > 0 && ratio <= 1)) {
                    problems.add(path + ": ratio 必须在 (0,1] 内: " + ratio);
                    ratio = 1;
                }
                return LayoutSize.ratio(ratio);
            }
            case "flex" -> {
                double weight = readDouble(value, path, "flex", problems);
                if (!(weight > 0)) {
                    problems.add(path + ": flex 必须 > 0: " + weight);
                    weight = 1;
                }
                return LayoutSize.flex(weight);
            }
            case "auto" -> {
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                    problems.add(path + ": auto 必须是规则名字符串");
                    return LayoutSize.FLEX_ONE;
                }
                String rule = value.getAsString();
                if (!AUTO_RULES.contains(rule)) {
                    problems.add(path + ": 未知 auto 规则 '" + rule + "'（已知: " + AUTO_RULES + "）");
                }
                return LayoutSize.auto(rule);
            }
            default -> {
                return LayoutSize.FLEX_ONE;
            }
        }
    }

    // ==================== 基础读取 ====================

    private static String readString(JsonObject json, String key, String path, List<String> problems) {
        JsonElement element = json.get(key);
        if (element == null || element.isJsonNull()) {
            problems.add(path + ": 缺少字段 " + key);
            return null;
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            problems.add(path + ": 字段 " + key + " 必须是字符串");
            return null;
        }
        return element.getAsString();
    }

    private static int readInt(JsonObject json, String key, int fallback, String path,
                               List<String> problems) {
        JsonElement element = json.get(key);
        if (element == null || element.isJsonNull()) {
            return fallback;
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            problems.add(path + ": 字段 " + key + " 必须是数字");
            return fallback;
        }
        return element.getAsInt();
    }

    private static boolean readBoolean(JsonObject json, String key, boolean fallback, String path,
                                       List<String> problems) {
        JsonElement element = json.get(key);
        if (element == null || element.isJsonNull()) {
            return fallback;
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            problems.add(path + ": 字段 " + key + " 必须是布尔值");
            return fallback;
        }
        return element.getAsBoolean();
    }

    private static double readDouble(JsonElement element, String path, String key,
                                     List<String> problems) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            problems.add(path + ": size." + key + " 必须是数字");
            return 0;
        }
        double value = element.getAsDouble();
        if (!Double.isFinite(value)) {
            problems.add(path + ": size." + key + " 必须是有限数: " + value);
            return 0;
        }
        return value;
    }
}
