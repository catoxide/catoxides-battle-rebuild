package example.contentpack.containeroverhaul.ui;

import com.catoxide.catoxidesbattlerebuild.core.ui.UiRect;

import java.util.ArrayList;
import java.util.List;

/**
 * 把一组并起来的面板求解成「一块大面板」：组的最小覆盖矩形 + 要留白的洞 + 格底。
 *
 * <p>不做凹形轮廓。合并组里原来的边（悬浮板自己的边框、原版面板朝缝的那条边）都落在覆盖
 * 矩形内部，由板身色盖掉；覆盖矩形按九宫格重画一圈外框，结果就是一块干净的大面板。
 * {@link Panel.Mode#FRAME} 的板身本来就留给原版贴图，它的内部按角宽内缩成洞，板身填充
 * 绕开这些洞 —— 原版贴图原样透出来。跨画法允许小面积重叠，洞再按悬浮板矩形扣掉，
 * 所以压进外框里的悬浮板不会被原版贴图盖住。
 *
 * <p>组不是矩形时（外框只占上半、悬浮板挂在右侧），覆盖矩形会在空当处补出板身：这是
 * 「一块面板」的代价，也是要的效果 —— 不出现凹口，不出现被盖掉一半的旧边。
 *
 * <p>纯逻辑：只认 {@link UiRect}。自检见 {@code SidePanelSelfTest}：把 {@link #filled}
 * 的结果光栅化，要求除洞以外逐像素等于覆盖矩形的九宫格。
 */
public final class PanelCover {

    /** 一块并起来的面板的画法：外框画在 {@code rect} 上，板身填 {@link #filled} 的结果。 */
    public record Cover(UiRect rect, List<UiRect> holes, List<UiRect> cells) {

        public Cover {
            holes = List.copyOf(holes);
            cells = List.copyOf(cells);
        }
    }

    private PanelCover() {
    }

    public static Cover solve(PanelMerge.Group group, int corner) {
        // 外框的留白洞按整块悬浮板的矩形扣掉：跨画法允许往里压一点，压在洞上的部分
        // 归板身（否则原版贴图会在悬浮板上透出来）。
        List<UiRect> bodies = new ArrayList<>();
        for (Panel panel : group.panels()) {
            if (panel.mode() == Panel.Mode.BODY) {
                bodies.add(panel.rect());
            }
        }
        List<UiRect> holes = new ArrayList<>();
        for (UiRect hole : group.holes(corner)) {
            List<UiRect> rest = List.of(hole);
            for (UiRect body : bodies) {
                rest = subtractAll(rest, body);
            }
            holes.addAll(rest);
        }
        return new Cover(group.bounds(), holes, group.cells());
    }

    /**
     * 板身要涂的矩形：覆盖矩形按角宽内缩后再挖掉留白洞，逐洞切成至多四块。
     *
     * <p>内缩是为了让外框的拉伸条压在板身之上；洞的切分保证没有任何一笔越过洞的边界。
     */
    public static List<UiRect> filled(UiRect rect, int corner, List<UiRect> holes) {
        int innerWidth = rect.width() - corner * 2;
        int innerHeight = rect.height() - corner * 2;
        if (innerWidth <= 0 || innerHeight <= 0) {
            return List.of();
        }
        List<UiRect> pieces = new ArrayList<>();
        pieces.add(new UiRect(rect.x() + corner, rect.y() + corner, innerWidth, innerHeight));
        for (UiRect hole : holes) {
            pieces = subtractAll(pieces, hole);
        }
        return pieces;
    }

    private static List<UiRect> subtractAll(List<UiRect> rects, UiRect hole) {
        List<UiRect> next = new ArrayList<>(rects.size() + 3);
        for (UiRect rect : rects) {
            next.addAll(subtract(rect, hole));
        }
        return next;
    }

    /** 从 {@code rect} 里挖掉 {@code hole}：剩下的部分切成左 / 右 / 上中 / 下中四块。 */
    private static List<UiRect> subtract(UiRect rect, UiRect hole) {
        int left = Math.max(rect.x(), hole.x());
        int top = Math.max(rect.y(), hole.y());
        int right = Math.min(rect.x() + rect.width(), hole.x() + hole.width());
        int bottom = Math.min(rect.y() + rect.height(), hole.y() + hole.height());
        if (left >= right || top >= bottom) {
            return List.of(rect);
        }
        List<UiRect> pieces = new ArrayList<>(4);
        if (left > rect.x()) {
            pieces.add(new UiRect(rect.x(), rect.y(), left - rect.x(), rect.height()));
        }
        int rightEdge = rect.x() + rect.width();
        if (right < rightEdge) {
            pieces.add(new UiRect(right, rect.y(), rightEdge - right, rect.height()));
        }
        if (top > rect.y()) {
            pieces.add(new UiRect(left, rect.y(), right - left, top - rect.y()));
        }
        int bottomEdge = rect.y() + rect.height();
        if (bottom < bottomEdge) {
            pieces.add(new UiRect(left, bottom, right - left, bottomEdge - bottom));
        }
        return pieces;
    }
}
