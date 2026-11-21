package example.contentpack.tech.client.layout;

import java.util.List;

/**
 * 分栏树的一个节点：要么是容器（{@code row}/{@code column}），要么是面板叶。
 *
 * <p>容器节点的子节点沿主轴首尾相接，交叉轴铺满父级；叶节点由屏按 {@code panel} id 绘制。
 * 尺寸、最小尺寸、折叠态都在这里声明，求解见 {@link LayoutSolver}。
 *
 * <p>最小尺寸按轴声明（{@code minWidth}/{@code minHeight}）：节点自己的声明值只是下限，
 * 容器还会把子树的需要聚合上来 —— 行 = 宽度求和 / 高度取最大，列 = 宽度取最大 / 高度求和。
 * 所以「物品栏需要 166 宽」写在物品栏节点上，右侧那列自然就窄不过 166，不用在列上抄一遍。
 *
 * <p>冻结值：解析完成后的树不再改。拖拽分栏在屏侧改的是布局文件再重解，不在树上就地改。
 */
public final class LayoutNode {

    public enum Kind {
        ROW,
        COLUMN
    }

    private final Kind kind;
    private final String panel;
    private final LayoutSize size;
    private final int minWidth;
    private final int minHeight;
    private final boolean collapsible;
    private final boolean collapsed;
    private final int collapsedSize;
    private final List<LayoutNode> children;

    private LayoutNode(Kind kind, String panel, LayoutSize size, int minWidth, int minHeight,
                       boolean collapsible, boolean collapsed, int collapsedSize,
                       List<LayoutNode> children) {
        this.kind = kind;
        this.panel = panel;
        this.size = size;
        this.minWidth = minWidth;
        this.minHeight = minHeight;
        this.collapsible = collapsible;
        this.collapsed = collapsed;
        this.collapsedSize = collapsedSize;
        this.children = List.copyOf(children);
    }

    /** 两轴同值的便捷构造：{@code min} 同时是宽高下限。 */
    public static LayoutNode container(Kind kind, LayoutSize size, int min,
                                       boolean collapsible, boolean collapsed, int collapsedSize,
                                       List<LayoutNode> children) {
        return container(kind, size, min, min, collapsible, collapsed, collapsedSize, children);
    }

    public static LayoutNode container(Kind kind, LayoutSize size, int minWidth, int minHeight,
                                       boolean collapsible, boolean collapsed, int collapsedSize,
                                       List<LayoutNode> children) {
        if (kind == null) {
            throw new IllegalArgumentException("容器必须有 kind");
        }
        if (children.isEmpty()) {
            throw new IllegalArgumentException("容器必须有子节点");
        }
        return new LayoutNode(kind, null, size, minWidth, minHeight,
                collapsible, collapsed, collapsedSize, children);
    }

    public static LayoutNode panel(String panel, LayoutSize size, int min) {
        return panel(panel, size, min, min);
    }

    public static LayoutNode panel(String panel, LayoutSize size, int minWidth, int minHeight) {
        if (panel == null || panel.isEmpty()) {
            throw new IllegalArgumentException("面板叶必须有 panel");
        }
        return new LayoutNode(null, panel, size, minWidth, minHeight,
                false, false, 0, List.of());
    }

    public boolean isLeaf() {
        return panel != null;
    }

    public Kind kind() {
        return kind;
    }

    public String panel() {
        return panel;
    }

    public LayoutSize size() {
        return size;
    }

    public int minWidth() {
        return minWidth;
    }

    public int minHeight() {
        return minHeight;
    }

    /** 宽度方向的最小尺寸：自己的声明值与子树需要聚合后取大。 */
    public int requiredWidth() {
        int declared = Math.max(0, minWidth);
        if (isLeaf()) {
            return declared;
        }
        int derived = 0;
        if (kind == Kind.ROW) {
            for (LayoutNode child : children) {
                derived += child.requiredWidth();
            }
        } else {
            for (LayoutNode child : children) {
                derived = Math.max(derived, child.requiredWidth());
            }
        }
        return Math.max(declared, derived);
    }

    /** 高度方向的最小尺寸：自己的声明值与子树需要聚合后取大。 */
    public int requiredHeight() {
        int declared = Math.max(0, minHeight);
        if (isLeaf()) {
            return declared;
        }
        int derived = 0;
        if (kind == Kind.ROW) {
            for (LayoutNode child : children) {
                derived = Math.max(derived, child.requiredHeight());
            }
        } else {
            for (LayoutNode child : children) {
                derived += child.requiredHeight();
            }
        }
        return Math.max(declared, derived);
    }

    public boolean collapsible() {
        return collapsible;
    }

    public boolean collapsed() {
        return collapsed;
    }

    public int collapsedSize() {
        return collapsedSize;
    }

    public List<LayoutNode> children() {
        return children;
    }

    /** 换尺寸，其余字段原样保留（树不可变，编辑产出新树）。 */
    public LayoutNode withSize(LayoutSize size) {
        return new LayoutNode(kind, panel, size, minWidth, minHeight,
                collapsible, collapsed, collapsedSize, children);
    }

    public LayoutNode withCollapsed(boolean collapsed) {
        return new LayoutNode(kind, panel, size, minWidth, minHeight,
                collapsible, collapsed, collapsedSize, children);
    }

    public LayoutNode withChildren(List<LayoutNode> children) {
        if (isLeaf()) {
            throw new IllegalArgumentException("面板叶不能换 children");
        }
        return new LayoutNode(kind, panel, size, minWidth, minHeight,
                collapsible, collapsed, collapsedSize, children);
    }
}
