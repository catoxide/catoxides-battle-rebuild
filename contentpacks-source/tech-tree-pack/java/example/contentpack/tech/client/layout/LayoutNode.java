package example.contentpack.tech.client.layout;

import java.util.List;

/**
 * 分栏树的一个节点：要么是容器（{@code row}/{@code column}），要么是面板叶。
 *
 * <p>容器节点的子节点沿主轴首尾相接，交叉轴铺满父级；叶节点由屏按 {@code panel} id 绘制。
 * 尺寸、最小尺寸、折叠态都在这里声明，求解见 {@link LayoutSolver}。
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
    private final int min;
    private final boolean collapsible;
    private final boolean collapsed;
    private final int collapsedSize;
    private final List<LayoutNode> children;

    private LayoutNode(Kind kind, String panel, LayoutSize size, int min,
                       boolean collapsible, boolean collapsed, int collapsedSize,
                       List<LayoutNode> children) {
        this.kind = kind;
        this.panel = panel;
        this.size = size;
        this.min = min;
        this.collapsible = collapsible;
        this.collapsed = collapsed;
        this.collapsedSize = collapsedSize;
        this.children = List.copyOf(children);
    }

    public static LayoutNode container(Kind kind, LayoutSize size, int min,
                                       boolean collapsible, boolean collapsed, int collapsedSize,
                                       List<LayoutNode> children) {
        if (kind == null) {
            throw new IllegalArgumentException("容器必须有 kind");
        }
        if (children.isEmpty()) {
            throw new IllegalArgumentException("容器必须有子节点");
        }
        return new LayoutNode(kind, null, size, min, collapsible, collapsed, collapsedSize, children);
    }

    public static LayoutNode panel(String panel, LayoutSize size, int min) {
        if (panel == null || panel.isEmpty()) {
            throw new IllegalArgumentException("面板叶必须有 panel");
        }
        return new LayoutNode(null, panel, size, min, false, false, 0, List.of());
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

    public int min() {
        return min;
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
}
