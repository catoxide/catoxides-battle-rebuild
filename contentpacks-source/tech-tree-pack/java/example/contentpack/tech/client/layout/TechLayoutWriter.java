package example.contentpack.tech.client.layout;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * 布局树 → JSON 文本，供玩家覆盖文件的写回。
 *
 * <p>写出的形状必须能被 {@link TechLayoutLoader#parse} 原样读回（往返自检兜底）：
 * 字段只写解析器认识的，缺省语义（容器 {@code min=0}、叶 {@code min} 走面板默认）也显式写出，
 * 免得「写出去再读回来」因为缺字段而悄悄变了值。
 */
public final class TechLayoutWriter {

    private TechLayoutWriter() {
    }

    public static String toJson(LayoutNode root) {
        JsonObject json = new JsonObject();
        json.addProperty("schemaVersion", TechLayoutLoader.SCHEMA_VERSION);
        json.add("root", node(root));
        return new GsonBuilder().setPrettyPrinting().create().toJson(json) + "\n";
    }

    private static JsonObject node(LayoutNode node) {
        JsonObject json = new JsonObject();
        if (node.isLeaf()) {
            json.addProperty("panel", node.panel());
        } else {
            json.addProperty("kind", node.kind() == LayoutNode.Kind.ROW ? "row" : "column");
        }
        json.add("size", size(node.size()));
        if (node.minWidth() == node.minHeight()) {
            json.addProperty("min", node.minWidth());
        } else {
            json.addProperty("minWidth", node.minWidth());
            json.addProperty("minHeight", node.minHeight());
        }
        if (!node.isLeaf() && node.collapsible()) {
            json.addProperty("collapsible", true);
            json.addProperty("collapsed", node.collapsed());
            json.addProperty("collapsedSize", node.collapsedSize());
        }
        if (!node.isLeaf()) {
            JsonArray children = new JsonArray();
            for (LayoutNode child : node.children()) {
                children.add(node(child));
            }
            json.add("children", children);
        }
        return json;
    }

    private static JsonObject size(LayoutSize size) {
        JsonObject json = new JsonObject();
        switch (size.kind()) {
            case FIXED -> number(json, "fixed", size.value());
            case RATIO -> number(json, "ratio", size.value());
            case FLEX -> number(json, "flex", size.value());
            case AUTO -> json.addProperty("auto", size.rule());
        }
        return json;
    }

    /** 整数尺寸写成整数，文件里不出现 {@code 26.0}。 */
    private static void number(JsonObject json, String key, double value) {
        if (value == Math.rint(value) && Math.abs(value) <= Integer.MAX_VALUE) {
            json.addProperty(key, (int) value);
        } else {
            json.addProperty(key, value);
        }
    }
}
