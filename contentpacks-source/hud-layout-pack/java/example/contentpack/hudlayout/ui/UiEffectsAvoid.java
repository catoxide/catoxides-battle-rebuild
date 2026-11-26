package example.contentpack.hudlayout.ui;

import com.catoxide.catoxidesbattlerebuild.core.ui.UiRect;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 效果列和浮板打架时的自动挪位。手动写了锚定（{@code ui-layout.json} 里的 {@code effects}）
 * 就不走这里 —— 玩家定的位置优先。
 *
 * <p>原版把图标列画在面板右边 {@link #GAP}px、从面板顶往下摞，宽 120（带文字）或 32（紧凑）。
 * 浮板贴着面板右边、板顶随行数上移，行数一多就正好压在这列上。这里按原版的画法把整列
 * 当成一个矩形，依次试「右宽 → 左宽 → 右紧凑 → 左紧凑」，第一个既不上屏外、
 * 也不压任何可拖元素的就采用；全都不行就返回 {@code null}，保持原版（宁可压着也不乱飞）。
 *
 * <p>纯计算，不碰屏幕/事件：自检直接跑它。
 */
public final class UiEffectsAvoid {

    /** 与 {@link UiEffectsAnchor#VANILLA} 的 {@code gapX} 同一口径。 */
    public static final int GAP = 2;
    /** 带文字的整列宽（原版 {@code effect_background_large}）。 */
    public static final int WIDE = 120;
    /** 只有图标的紧凑列宽（原版 {@code effect_background_small}）。 */
    public static final int COMPACT = 32;

    /** 采用的水平位置（原版 {@code i} 的语义：整列左边缘）与是否紧凑。 */
    public record Placement(int x, boolean compact) {}

    private UiEffectsAvoid() {
    }

    /**
     * @param panel       可见面板矩形（{@code x + width} 就是原版右侧锚点的落点）
     * @param effectCount 原版 {@code getActiveEffects().size()}，与它算列高同一口径
     * @param obstacles   这一屏上现在占着地方的可拖元素矩形
     * @return {@code null} = 保持原版位置
     */
    public static @Nullable Placement place(UiRect panel, int effectCount, List<UiRect> obstacles,
                                            int screenWidth, int screenHeight) {
        if (obstacles.isEmpty()) {
            return null;
        }
        int height = UiEffectsAnchor.blockHeight(effectCount);
        int top = panel.y();
        if (top < 0 || top + height > screenHeight) {
            return null;
        }
        int right = panel.x() + panel.width() + GAP;
        int left = panel.x() - GAP;

        Placement[] candidates = {
                candidate(right, top, WIDE, height, false, obstacles, screenWidth),
                candidate(left - WIDE, top, WIDE, height, false, obstacles, screenWidth),
                candidate(right, top, COMPACT, height, true, obstacles, screenWidth),
                candidate(left - COMPACT, top, COMPACT, height, true, obstacles, screenWidth),
        };
        for (Placement candidate : candidates) {
            if (candidate != null) {
                return candidate;
            }
        }
        return null;
    }

    private static @Nullable Placement candidate(int x, int y, int width, int height, boolean compact,
                                                 List<UiRect> obstacles, int screenWidth) {
        if (x < 0 || x + width > screenWidth) {
            return null;
        }
        UiRect column = new UiRect(x, y, width, height);
        for (UiRect obstacle : obstacles) {
            if (overlaps(column, obstacle)) {
                return null;
            }
        }
        return new Placement(x, compact);
    }

    private static boolean overlaps(UiRect a, UiRect b) {
        return a.x() < b.x() + b.width() && b.x() < a.x() + a.width()
                && a.y() < b.y() + b.height() && b.y() < a.y() + a.height();
    }
}
