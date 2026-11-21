package example.contentpack.tech.client.layout;

/**
 * 分栏节点的尺寸规格：四选一。
 *
 * <ul>
 *   <li>{@code fixed}：像素，原样给；</li>
 *   <li>{@code ratio}：父级可分配长度的比例，(0,1]；</li>
 *   <li>{@code flex}：剩余空间按权重分；</li>
 *   <li>{@code auto}：交给运行时规则算（如物品栏解锁行数）。</li>
 * </ul>
 *
 * <p>解析与求解都在 {@link TechLayoutLoader} / {@link LayoutSolver}，这里只装值。
 */
public record LayoutSize(Kind kind, double value, String rule) {

    public enum Kind {
        FIXED,
        RATIO,
        FLEX,
        AUTO
    }

    public static final LayoutSize FLEX_ONE = flex(1);

    public static LayoutSize fixed(double px) {
        return new LayoutSize(Kind.FIXED, px, null);
    }

    public static LayoutSize ratio(double ratio) {
        return new LayoutSize(Kind.RATIO, ratio, null);
    }

    public static LayoutSize flex(double weight) {
        return new LayoutSize(Kind.FLEX, weight, null);
    }

    public static LayoutSize auto(String rule) {
        return new LayoutSize(Kind.AUTO, 0, rule);
    }
}
