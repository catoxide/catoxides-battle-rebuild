package example.contentpack.containeroverhaul.ui;

import com.catoxide.catoxidesbattlerebuild.core.ui.UiRect;

import java.util.ArrayList;
import java.util.List;

/**
 * 面板合并：贴在一起的板并成一圈外框。两条连接规则：
 *
 * <ul>
 *   <li><b>同画法</b>（板身 ↔ 板身、外框 ↔ 外框）：层级相同，并且贴边、面积相交或间隙不超过
 *       {@link #DOCK_TOLERANCE} 就算连上 —— 主框之外的框之间也按同一口径，不用严丝合缝。
 *       层级不同各画各的。</li>
 *   <li><b>跨画法</b>（原版上半部分的 4px 外框 ↔ 悬浮板）：满足下面任一条就算连上——
 *       <ul>
 *         <li><b>贴合</b>：一条轴上的间隙不超过 {@link #DOCK_TOLERANCE}、另一条轴上至少重叠
 *             {@link #MIN_DOCK_OVERLAP}。悬浮板按 {@code SidePanel.BOARD_GAP} 挂在面板右侧，
 *             正是这种情况。贴着之后往里压 {@link #DOCK_TOLERANCE} 以内也算连上
 *             （「完全贴紧或进去一点」），压得再深就落到下一条。</li>
 *         <li><b>内嵌</b>：板心落在外框里（{@link #embedded}）。模块挂在主面板内部时两者
 *             本来就没有「缝」可言；合并后覆盖矩形取并包围盒，模块多出去的那截就是主框长大的部分。</li>
 *       </ul></li>
 * </ul>
 *
 * <p>跨画法允许小面积重叠，靠的是 {@link PanelCover} 把外框的留白洞按悬浮板的矩形扣掉：
 * 压在洞上的部分由板身覆盖，不会出现「留白挖进悬浮板」。
 *
 * <p>一组只取<b>一个最小覆盖矩形</b>（{@link Group#bounds()}）：不做凹形轮廓。组里原来的
 * 边（悬浮板自己的边框、原版面板朝缝的那条边）由 {@link PanelCover} 用板身色盖掉，
 * 再按包围盒画一圈外框 —— 合并结果就是「一块大面板」。
 */
public final class PanelMerge {

    /** 跨画法允许的间隙上限（= {@code SidePanel.BOARD_GAP}，只在这里写一次）。 */
    public static final int DOCK_TOLERANCE = 4;
    /** 跨画法时另一条轴至少要重叠这么多，免得只擦一个边角就被判定为「贴着」。 */
    public static final int MIN_DOCK_OVERLAP = 8;

    private PanelMerge() {
    }

    /** 一组并起来的面板，按声明顺序。 */
    public record Group(List<Panel> panels) {

        public Group {
            panels = List.copyOf(panels);
        }

        /** 唯一的最小覆盖矩形。 */
        public UiRect bounds() {
            int left = Integer.MAX_VALUE;
            int top = Integer.MAX_VALUE;
            int right = Integer.MIN_VALUE;
            int bottom = Integer.MIN_VALUE;
            for (Panel panel : panels) {
                UiRect rect = panel.rect();
                left = Math.min(left, rect.x());
                top = Math.min(top, rect.y());
                right = Math.max(right, rect.x() + rect.width());
                bottom = Math.max(bottom, rect.y() + rect.height());
            }
            return new UiRect(left, top, right - left, bottom - top);
        }

        /** 要留白的内部：{@link Panel.Mode#FRAME} 的板身让给原版贴图，按边框厚度内缩。 */
        public List<UiRect> holes(int corner) {
            List<UiRect> holes = new ArrayList<>();
            for (Panel panel : panels) {
                if (panel.mode() != Panel.Mode.FRAME) {
                    continue;
                }
                UiRect rect = panel.rect();
                if (rect.width() <= corner * 2 || rect.height() <= corner * 2) {
                    continue;
                }
                holes.add(new UiRect(rect.x() + corner, rect.y() + corner,
                        rect.width() - corner * 2, rect.height() - corner * 2));
            }
            return holes;
        }

        /** 组里的全部格底，按声明顺序。 */
        public List<UiRect> cells() {
            List<UiRect> cells = new ArrayList<>();
            for (Panel panel : panels) {
                cells.addAll(panel.cells());
            }
            return cells;
        }
    }

    /** 合并结果按连通块首次出现的顺序返回。 */
    public static List<Group> merge(List<Panel> panels) {
        int count = panels.size();
        int[] parent = new int[count];
        for (int i = 0; i < count; i++) {
            parent[i] = i;
        }
        for (int i = 0; i < count; i++) {
            for (int j = i + 1; j < count; j++) {
                if (connected(panels.get(i), panels.get(j))) {
                    parent[find(parent, i)] = find(parent, j);
                }
            }
        }

        List<Integer> roots = new ArrayList<>();
        List<List<Panel>> members = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int root = find(parent, i);
            int at = roots.indexOf(root);
            if (at < 0) {
                roots.add(root);
                members.add(new ArrayList<>());
                at = roots.size() - 1;
            }
            members.get(at).add(panels.get(i));
        }

        List<Group> groups = new ArrayList<>(roots.size());
        for (List<Panel> member : members) {
            groups.add(new Group(member));
        }
        return groups;
    }

    /** 两条连接规则的总入口：同画法与跨画法共用同一份容差，跨画法多看一条内嵌。 */
    static boolean connected(Panel a, Panel b) {
        if (a.mode() == b.mode()) {
            return a.level() == b.level()
                    && (touches(a.rect(), b.rect()) || docked(a.rect(), b.rect()));
        }
        Panel body = a.mode() == Panel.Mode.BODY ? a : b;
        Panel frame = body == a ? b : a;
        return docked(body.rect(), frame.rect()) || embedded(body.rect(), frame.rect());
    }

    /**
     * 悬浮板大部分在外框里：板心落在外框内就算内嵌。模块挂进主面板内部时没有「缝」可言，
     * 合并后覆盖矩形取两块的外包围盒 —— 模块伸出主框的那截就是主框长大的部分。
     */
    static boolean embedded(UiRect body, UiRect frame) {
        return frame.contains(body.x() + body.width() / 2.0, body.y() + body.height() / 2.0);
    }

    /** 边贴边或面积相交；只有一个角相碰不算。 */
    static boolean touches(UiRect a, UiRect b) {
        int overlapX = Math.min(a.x() + a.width(), b.x() + b.width()) - Math.max(a.x(), b.x());
        int overlapY = Math.min(a.y() + a.height(), b.y() + b.height()) - Math.max(a.y(), b.y());
        return overlapX >= 0 && overlapY >= 0 && (overlapX > 0 || overlapY > 0);
    }

    /**
     * 两条轴都算「接近」：一条轴的间隙在 ±{@link #DOCK_TOLERANCE} 内（负数 = 往里压了这么多），
     * 另一条轴重叠够长。压得太深（超过容差）就当作手动重叠，各画各的。
     */
    public static boolean docked(UiRect a, UiRect b) {
        int overlapX = overlapX(a, b);
        int overlapY = overlapY(a, b);
        int gapX = gapX(a, b);
        int gapY = gapY(a, b);
        return near(gapY) && overlapX >= MIN_DOCK_OVERLAP
                || near(gapX) && overlapY >= MIN_DOCK_OVERLAP;
    }

    private static boolean near(int gap) {
        return gap >= -DOCK_TOLERANCE && gap <= DOCK_TOLERANCE;
    }

    /**
     * 悬浮板是否挂在某块更高优先级面板的下沿：板的顶边在对方底边 ±{@link #DOCK_TOLERANCE}
     * 内（含往里压一点），横向有足够重叠。行数变化时用它决定「钉住顶边、往另一头长」。
     */
    public static boolean dockedBelow(UiRect board, UiRect ceiling) {
        int ceilingBottom = ceiling.y() + ceiling.height();
        return board.y() >= ceilingBottom - DOCK_TOLERANCE
                && board.y() <= ceilingBottom + DOCK_TOLERANCE
                && overlapX(board, ceiling) >= MIN_DOCK_OVERLAP;
    }

    private static int overlapX(UiRect a, UiRect b) {
        return Math.min(a.x() + a.width(), b.x() + b.width()) - Math.max(a.x(), b.x());
    }

    private static int overlapY(UiRect a, UiRect b) {
        return Math.min(a.y() + a.height(), b.y() + b.height()) - Math.max(a.y(), b.y());
    }

    private static int gapX(UiRect a, UiRect b) {
        return Math.max(a.x(), b.x()) - Math.min(a.x() + a.width(), b.x() + b.width());
    }

    private static int gapY(UiRect a, UiRect b) {
        return Math.max(a.y(), b.y()) - Math.min(a.y() + a.height(), b.y() + b.height());
    }

    private static int find(int[] parent, int index) {
        int root = index;
        while (parent[root] != root) {
            root = parent[root];
        }
        while (parent[index] != root) {
            int next = parent[index];
            parent[index] = root;
            index = next;
        }
        return root;
    }
}
