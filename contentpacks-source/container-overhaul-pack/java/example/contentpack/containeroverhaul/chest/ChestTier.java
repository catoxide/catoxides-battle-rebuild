package example.contentpack.containeroverhaul.chest;

/**
 * 可升级箱子的容量档位（行 × 列）。
 *
 * <p>顺序即升级顺序：{@link #EMPTY}（0 格）→ 2×3 → 3×3 → 2×9 → 3×9 → 5×9。
 * 只能一级一级升；升级材料放进去被消耗，箱子记住当前档位。
 */
public enum ChestTier {

    EMPTY(0, 0),
    TWO_BY_THREE(2, 3),
    THREE_BY_THREE(3, 3),
    TWO_BY_NINE(2, 9),
    THREE_BY_NINE(3, 9),
    FIVE_BY_NINE(5, 9);

    private final int rows;
    private final int cols;

    ChestTier(int rows, int cols) {
        this.rows = rows;
        this.cols = cols;
    }

    public int rows() {
        return rows;
    }

    public int cols() {
        return cols;
    }

    /** 可存物品的格数。{@link #EMPTY} 为 0。 */
    public int capacity() {
        return rows * cols;
    }

    /** 下一档；满级返回 {@code null}。 */
    public ChestTier next() {
        int index = ordinal() + 1;
        return index < values().length ? values()[index] : null;
    }

    public boolean isMax() {
        return next() == null;
    }

    public static ChestTier byOrdinal(int ordinal) {
        ChestTier[] all = values();
        return all[Math.max(0, Math.min(ordinal, all.length - 1))];
    }
}
