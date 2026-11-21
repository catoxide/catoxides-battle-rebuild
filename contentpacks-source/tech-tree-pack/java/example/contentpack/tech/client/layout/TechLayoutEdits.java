package example.contentpack.tech.client.layout;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * 布局树的结构编辑：按「从根往下的子节点下标」寻址，返回新树（原树不动）。
 *
 * <p>屏侧拖拽 / 折叠只产出新树，再交给 {@link TechLayoutStore#apply} 落文件；
 * 路径越界或指向叶节点时原样返回，不做就地修改，也不抛异常打崩界面。
 */
public final class TechLayoutEdits {

    private TechLayoutEdits() {
    }

    /** 把 path 指向的节点替换成 {@code edit} 的结果；路径不合法时返回原树。 */
    public static LayoutNode replace(LayoutNode root, int[] path, UnaryOperator<LayoutNode> edit) {
        if (root == null || path == null) {
            return root;
        }
        return replace(root, path, 0, edit);
    }

    /**
     * 交换两个面板在树里的位置，返回新树；无法交换时返回 {@code null}。
     *
     * <p>规则只有两条：同父兄弟交换顺序；分属根的两个孩子（两栏）时整栏换边。
     * 尺寸跟着节点走——侧栏换到左边仍是原来的固定宽度，不会因为换了位置被重新分配。
     */
    public static @Nullable LayoutNode swapPanels(LayoutNode root, String panelA, String panelB) {
        if (root == null || root.isLeaf() || panelA == null || panelB == null
                || panelA.equals(panelB)) {
            return null;
        }
        int[] a = findPanel(root, panelA, new int[0]);
        int[] b = findPanel(root, panelB, new int[0]);
        if (a == null || b == null) {
            return null;
        }
        if (a.length >= 2 && b.length >= 2 && a[0] == b[0]) {
            LayoutNode column = root.children().get(a[0]);
            List<LayoutNode> children = new ArrayList<>(column.children());
            Collections.swap(children, a[1], b[1]);
            return replace(root, new int[]{a[0]}, node -> node.withChildren(children));
        }
        if (a.length >= 2 && b.length >= 2) {
            List<LayoutNode> children = new ArrayList<>(root.children());
            Collections.swap(children, a[0], b[0]);
            return root.withChildren(children);
        }
        if (a.length == 1 && b.length == 1) {
            List<LayoutNode> children = new ArrayList<>(root.children());
            Collections.swap(children, a[0], b[0]);
            return root.withChildren(children);
        }
        return null;
    }

    private static int[] findPanel(LayoutNode node, String panel, int[] prefix) {
        if (node.isLeaf()) {
            return node.panel().equals(panel) ? prefix : null;
        }
        List<LayoutNode> children = node.children();
        for (int i = 0; i < children.size(); i++) {
            int[] found = findPanel(children.get(i), panel, childPath(prefix, i));
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** 子节点路径：在父路径后面接一个下标。 */
    public static int[] childPath(int[] parentPath, int index) {
        if (parentPath == null) {
            return new int[]{index};
        }
        int[] path = new int[parentPath.length + 1];
        System.arraycopy(parentPath, 0, path, 0, parentPath.length);
        path[parentPath.length] = index;
        return path;
    }

    private static LayoutNode replace(LayoutNode node, int[] path, int depth,
                                      UnaryOperator<LayoutNode> edit) {
        if (depth == path.length) {
            return edit.apply(node);
        }
        if (node.isLeaf()) {
            return node;
        }
        int index = path[depth];
        List<LayoutNode> children = node.children();
        if (index < 0 || index >= children.size()) {
            return node;
        }
        List<LayoutNode> updated = new ArrayList<>(children);
        updated.set(index, replace(children.get(index), path, depth + 1, edit));
        return node.withChildren(updated);
    }
}
