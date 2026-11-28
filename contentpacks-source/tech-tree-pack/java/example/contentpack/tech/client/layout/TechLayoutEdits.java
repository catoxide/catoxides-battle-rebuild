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

    /** 分栏线拖拽写哪一侧：优先写可定长的一侧，两侧都是弹性尺寸时把这条线本身定长。 */
    public enum DividerMode {
        NONE,
        LEAD_FIXED,
        TRAIL_FIXED,
        BOTH_FIXED
    }

    private TechLayoutEdits() {
    }

    /**
     * 分栏线能不能拖、拖的时候改谁。
     *
     * <p>只要邻座可定长（fixed/ratio），就只写邻座：auto 声明的节点（物品栏这类按解锁
     * 行数现算的）继续热申报，手拖等于改邻座的长度。
     *
     * <p>两侧都不是 fixed/ratio 时线照样要能拖，否则 auto/flex 相邻的边界整条消失
     * （存量布局里物品栏下沿就是这么丢的）。边界要跟着光标，就必须写 lead 的长度；
     * 若 trail 是 flex，它会把剩余吃掉、整列仍是满的，只写 lead 即可；若 trail 也是
     * 弹性尺寸里没有 flex 的那一侧（auto），不写它整列就会空出一截，所以两侧一起定长。
     * 这与 {@code design/PLAN_2026-11-21_研究界面容器化与分栏布局.md} §4.4 一致：
     * 手动拖过的轴转 fixed。
     */
    public static DividerMode dividerMode(LayoutNode lead, LayoutNode trail) {
        if (lead == null || trail == null || lead.collapsed() || trail.collapsed()) {
            return DividerMode.NONE;
        }
        boolean leadDeterminate = determinate(lead);
        boolean trailDeterminate = determinate(trail);
        if (leadDeterminate && trailDeterminate) {
            return DividerMode.BOTH_FIXED;
        }
        if (leadDeterminate) {
            return DividerMode.LEAD_FIXED;
        }
        if (trailDeterminate) {
            return DividerMode.TRAIL_FIXED;
        }
        return trail.size().kind() == LayoutSize.Kind.FLEX
                ? DividerMode.LEAD_FIXED
                : DividerMode.BOTH_FIXED;
    }

    private static boolean determinate(LayoutNode node) {
        LayoutSize.Kind kind = node.size().kind();
        return kind == LayoutSize.Kind.FIXED || kind == LayoutSize.Kind.RATIO;
    }

    /**
     * 把分栏线拖到父容器主轴上的 {@code boundary}，返回新树；不可拖或尺寸没变时返回原树。
     *
     * <p>{@code boundary} 是「父容器起点到线」的累计偏移，不是相邻节点自己的长度：
     * 减 {@code leadStart} 才是线上面/左边节点的长度，{@code trailEnd} 减它才是下面/右边
     * 节点的长度。直接拿累计值当长度写进节点会撑爆父容器，求解器再把上面的一起压到 min
     * ——那正是「点第三个的下边缘，上面全折叠」的成因。
     *
     * <p>{@code leadStart}/{@code trailEnd} 是这一对相邻节点在父容器主轴上的起止偏移，
     * 由屏从解出来的矩形取；两端各自留够 {@code leadFloor}/{@code trailFloor}。
     */
    public static LayoutNode resizeBoundary(LayoutNode root, int[] parentPath, int index,
                                            int leadStart, int trailEnd, int boundary,
                                            int leadFloor, int trailFloor) {
        if (root == null || parentPath == null) {
            return root;
        }
        LayoutNode parent = nodeAt(root, parentPath);
        if (parent == null || parent.isLeaf()) {
            return root;
        }
        List<LayoutNode> children = parent.children();
        if (index < 0 || index + 1 >= children.size()) {
            return root;
        }
        LayoutNode lead = children.get(index);
        LayoutNode trail = children.get(index + 1);
        DividerMode mode = dividerMode(lead, trail);
        if (mode == DividerMode.NONE) {
            return root;
        }
        int lo = leadStart + Math.max(0, leadFloor);
        int hi = trailEnd - Math.max(0, trailFloor);
        if (hi < lo) {
            return root;
        }
        int cursor = Math.max(lo, Math.min(hi, boundary));
        int leadSize = Math.max(0, cursor - leadStart);
        int trailSize = Math.max(0, trailEnd - cursor);
        List<LayoutNode> updated = new ArrayList<>(children);
        boolean changed = false;
        if (mode != DividerMode.TRAIL_FIXED && !isFixedAt(lead, leadSize)) {
            updated.set(index, lead.withSize(LayoutSize.fixed(leadSize)));
            changed = true;
        }
        if (mode != DividerMode.LEAD_FIXED && !isFixedAt(trail, trailSize)) {
            updated.set(index + 1, trail.withSize(LayoutSize.fixed(trailSize)));
            changed = true;
        }
        if (!changed) {
            return root;
        }
        return replace(root, parentPath, node -> node.withChildren(updated));
    }

    private static boolean isFixedAt(LayoutNode node, int size) {
        return node.size().kind() == LayoutSize.Kind.FIXED
                && Math.abs(node.size().value() - size) < 0.5;
    }

    private static @Nullable LayoutNode nodeAt(LayoutNode node, int[] path) {
        LayoutNode current = node;
        for (int index : path) {
            if (current.isLeaf() || index < 0 || index >= current.children().size()) {
                return null;
            }
            current = current.children().get(index);
        }
        return current;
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
