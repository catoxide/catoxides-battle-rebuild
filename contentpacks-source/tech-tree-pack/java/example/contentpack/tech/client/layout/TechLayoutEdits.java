package example.contentpack.tech.client.layout;

import java.util.ArrayList;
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
