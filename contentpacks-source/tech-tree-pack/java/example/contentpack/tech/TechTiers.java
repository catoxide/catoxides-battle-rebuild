package example.contentpack.tech;

/**
 * 研究目标 tier 的统一换算：最低转速、应力倍率、自动研究上限与手动加成。
 *
 * <p>tier 0..5 与最低转速 8 / 16 / 32 / 64 / 128 / 256 RPM 一一对应，
 * 应力倍率同为每级 ×2（tier 0 为基准 8 SU，tier 5 为 256 SU）。
 * 这里只做整数换算，不读存档、不碰世界状态。
 */
public final class TechTiers {

    public static final int MIN_TIER = 0;
    public static final int MAX_TIER = 5;
    /** tier 0 的最低转速（RPM）。 */
    public static final int BASE_RPM = 8;
    /** tier 0 的应力占用（SU）。 */
    public static final float BASE_STRESS = 8.0F;
    /** 自动研究最多贡献解锁成本的 40%（向下取整，保证不超过 40%）。 */
    private static final int AUTO_NUMERATOR = 2;
    private static final int AUTO_DENOMINATOR = 5;
    /** 自动研究满 40% 后，手动提交的点数加成。 */
    private static final float MANUAL_BONUS = 1.2F;

    private TechTiers() {
    }

    public static int clamp(int tier) {
        return Math.max(MIN_TIER, Math.min(MAX_TIER, tier));
    }

    public static int minRpm(int tier) {
        return BASE_RPM << clamp(tier);
    }

    public static float stressImpact(int tier) {
        return BASE_STRESS * (1 << clamp(tier));
    }

    /** 自动研究上限（点数）；成本为 0 表示不需要点数。 */
    public static int autoCap(int researchCost) {
        return researchCost <= 0 ? 0 : researchCost * AUTO_NUMERATOR / AUTO_DENOMINATOR;
    }

    public static boolean autoComplete(int autoPoints, int researchCost) {
        int cap = autoCap(researchCost);
        return cap > 0 && autoPoints >= cap;
    }

    
    /** 没有显式声明 researchCost 时的缺省值：tier 0 = 8，逐级翻倍。 */
    public static int defaultResearchCost(int tier) {
        return BASE_RPM << clamp(tier);
    }

    /**
     * 结算用的有效成本：自动研究满 40% 后，总需求按 ÷ {@link #MANUAL_BONUS} 折算
     * （等效于 8 张研究交付物 → 4 张）。自动未满时就是原成本。
     */
    public static int effectiveCost(int cost, int autoPoints) {
        if (cost <= 0 || !autoComplete(autoPoints, cost)) {
            return Math.max(0, cost);
        }
        return Math.max(0, Math.round(cost / MANUAL_BONUS));
    }

    /** 研究完成判定（含自动研究后的有效成本折算）。 */
    public static boolean completed(int autoPoints, int manualPoints, int cost) {
        return cost <= 0 || autoPoints + manualPoints >= effectiveCost(cost, autoPoints);
    }
}
