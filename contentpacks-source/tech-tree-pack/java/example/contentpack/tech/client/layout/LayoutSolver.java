package example.contentpack.tech.client.layout;

import com.catoxide.catoxidesbattlerebuild.core.ui.UiRect;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 分栏树求解：每帧把布局树解成一棵绝对坐标矩形树。
 *
 * <p>求解规则（与布局文件校验口径配套，见 {@code design/PLAN_2026-11-21_研究界面容器化与分栏布局.md} §4.2）：
 * <ol>
 *   <li>fixed / auto / ratio 先算出确定长度，并按各自主轴最小尺寸抬底
 *       （{@link LayoutNode#requiredWidth()}/{@link LayoutNode#requiredHeight()}：
 *       声明值与子树需要聚合取大）；</li>
 *   <li>flex 分剩余空间，按权重取整，最后一份吃余数，同样抬到最小尺寸；</li>
 *   <li>仍然超订时按「flex → auto/ratio → fixed」让步到 min —— fixed 最晚被压缩，
 *       这就是「最小尺寸钳制顺序 固定→auto→flex」的实际含义；</li>
 *   <li>让步到 min 仍不够时按剩余长度截断并 WARN 一次，不让矩形画出屏外。</li>
 * </ol>
 *
 * <p>折叠节点只占 {@code collapsedSize}，不求解子节点；屏侧据 {@link Solved#node()} 的
 * {@code collapsed()} 跳过绘制。
 *
 * <p>纯逻辑：不碰 Screen / Font / 文件。离线自检直接拿它跑。
 */
public final class LayoutSolver {

    /** auto 规则的运行时取值口；返回负数表示这条规则当前算不出来（按 0 处理并 WARN）。 */
    public interface AutoSizes {
        int resolve(String rule);
    }

    /** 解出来的节点：绝对 GUI 坐标 + 原节点 + 子节点（折叠/叶为空）。 */
    public record Solved(LayoutNode node, UiRect rect, List<Solved> children) {

        public Solved {
            children = List.copyOf(children);
        }

        public boolean isLeaf() {
            return node.isLeaf();
        }

        public String panel() {
            return node.panel();
        }

        /** 按面板 id 找解出来的矩形；找不到返回 {@code null}。 */
        public Solved find(String panelId) {
            if (panelId.equals(node.panel())) {
                return this;
            }
            for (Solved child : children) {
                Solved found = child.find(panelId);
                if (found != null) {
                    return found;
                }
            }
            return null;
        }

        /** 收集所有叶面板（含折叠节点下的？不含：折叠节点子树本来就没解）。 */
        public void collectLeaves(List<Solved> out) {
            if (isLeaf()) {
                out.add(this);
                return;
            }
            for (Solved child : children) {
                child.collectLeaves(out);
            }
        }
    }

    private LayoutSolver() {
    }

    public static Solved solve(LayoutNode root, int width, int height,
                               AutoSizes auto, Consumer<String> warning) {
        return solve(root, new UiRect(0, 0, width, height), auto, warning);
    }

    /** 从给定视口求整棵树：屏用它留出外边距，自检用全屏矩形。 */
    public static Solved solve(LayoutNode root, UiRect bounds,
                               AutoSizes auto, Consumer<String> warning) {
        return layout(root, bounds.x(), bounds.y(),
                Math.max(0, bounds.width()), Math.max(0, bounds.height()),
                auto, warning, "root");
    }

    private static Solved layout(LayoutNode node, int x, int y, int width, int height,
                                 AutoSizes auto, Consumer<String> warning, String path) {
        if (node.isLeaf() || node.collapsed()) {
            return new Solved(node, new UiRect(x, y, width, height), List.of());
        }

        boolean row = node.kind() == LayoutNode.Kind.ROW;
        int along = row ? width : height;
        int cross = row ? height : width;
        List<LayoutNode> children = node.children();
        int count = children.size();

        int[] sizes = new int[count];
        int[] mins = new int[count];
        boolean[] flex = new boolean[count];
        boolean[] autoRatio = new boolean[count];
        double ratioSum = 0;

        for (int i = 0; i < count; i++) {
            LayoutNode child = children.get(i);
            // 主轴最小尺寸 = 自己的声明与子树聚合的需要取大；交叉轴的最小尺寸由父级收缩时体现。
            mins[i] = row ? child.requiredWidth() : child.requiredHeight();
            if (child.collapsed()) {
                // 折叠态优先于 size：校验器已保证 min > collapsedSize，这里不再抬底
                sizes[i] = Math.max(0, child.collapsedSize());
                continue;
            }
            LayoutSize size = child.size();
            switch (size.kind()) {
                case FIXED -> sizes[i] = Math.max(mins[i], toPixels(size.value()));
                case RATIO -> {
                    ratioSum += size.value();
                    autoRatio[i] = true;
                    sizes[i] = Math.max(mins[i], toPixels(size.value() * along));
                }
                case AUTO -> {
                    int resolved = auto == null ? -1 : auto.resolve(size.rule());
                    if (resolved < 0) {
                        warning.accept(path + ": auto 规则 '" + size.rule() + "' 暂无取值，按 0 处理");
                        resolved = 0;
                    }
                    autoRatio[i] = true;
                    sizes[i] = Math.max(mins[i], resolved);
                }
                case FLEX -> {
                    flex[i] = true;
                    sizes[i] = mins[i];
                }
            }
        }

        if (ratioSum > 1.0 + 1.0e-9) {
            warning.accept(path + ": 同级 ratio 之和 " + ratioSum + " > 1，按超订处理");
        }

        int flexCount = 0;
        double weightSum = 0;
        int nonFlexTotal = 0;
        for (int i = 0; i < count; i++) {
            if (flex[i]) {
                flexCount++;
                weightSum += Math.max(0, children.get(i).size().value());
            } else {
                nonFlexTotal += sizes[i];
            }
        }

        if (flexCount > 0 && weightSum > 0) {
            int free = along - nonFlexTotal;
            if (free > 0) {
                int used = 0;
                int lastFlex = -1;
                for (int i = 0; i < count; i++) {
                    if (!flex[i]) {
                        continue;
                    }
                    int share = toPixels(free * children.get(i).size().value() / weightSum);
                    sizes[i] = Math.max(mins[i], share);
                    used += sizes[i];
                    lastFlex = i;
                }
                int leftover = free - used;
                if (leftover > 0 && lastFlex >= 0) {
                    sizes[lastFlex] += leftover;
                }
            }
        }

        int demand = 0;
        for (int size : sizes) {
            demand += size;
        }
        int overflow = demand - along;
        if (overflow > 0) {
            overflow = shrink(sizes, mins, flex, overflow);
            overflow = shrink(sizes, mins, autoRatio, overflow);
            overflow = shrinkFixed(sizes, mins, flex, autoRatio, overflow);
            if (overflow > 0) {
                warning.accept(path + ": 内容超出 " + (along + overflow) + " > " + along
                        + "，最小尺寸也放不下，截断");
            } else {
                warning.accept(path + ": 内容超订 " + demand + " > " + along + "，已按 min 收敛");
            }
        }

        List<Solved> solved = new ArrayList<>(count);
        int cursor = 0;
        for (int i = 0; i < count; i++) {
            int remaining = Math.max(0, along - cursor);
            int size = Math.min(sizes[i], remaining);
            int childX = row ? x + cursor : x;
            int childY = row ? y : y + cursor;
            int childWidth = row ? size : cross;
            int childHeight = row ? cross : size;
            solved.add(layout(children.get(i), childX, childY, childWidth, childHeight,
                    auto, warning, path + "/" + label(children.get(i), i)));
            cursor += size;
        }
        return new Solved(node, new UiRect(x, y, width, height), solved);
    }

    private static int shrink(int[] sizes, int[] mins, boolean[] eligible, int overflow) {
        for (int i = 0; i < sizes.length && overflow > 0; i++) {
            if (!eligible[i]) {
                continue;
            }
            int give = Math.min(overflow, sizes[i] - mins[i]);
            if (give > 0) {
                sizes[i] -= give;
                overflow -= give;
            }
        }
        return overflow;
    }

    /** fixed 的兜底压缩：只压到 min；折叠节点没有「min 语义」，压到 0。 */
    private static int shrinkFixed(int[] sizes, int[] mins, boolean[] flex, boolean[] autoRatio,
                                   int overflow) {
        for (int i = 0; i < sizes.length && overflow > 0; i++) {
            if (flex[i] || autoRatio[i]) {
                continue;
            }
            int floor = Math.min(sizes[i], mins[i]);
            int give = Math.min(overflow, sizes[i] - floor);
            if (give > 0) {
                sizes[i] -= give;
                overflow -= give;
            }
        }
        return overflow;
    }

    private static int toPixels(double value) {
        if (!Double.isFinite(value)) {
            return 0;
        }
        long rounded = Math.round(value);
        return (int) Math.max(0, Math.min(Integer.MAX_VALUE, rounded));
    }

    private static String label(LayoutNode node, int index) {
        return node.isLeaf() ? "panel:" + node.panel() : "child[" + index + "]";
    }
}
