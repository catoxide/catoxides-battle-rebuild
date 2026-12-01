package example.contentpack.durability;

import com.catoxide.catoxidesbattlerebuild.core.config.PackConfig;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 耐久降级配置：走内容包声明式配置（{@code config-declarations.json} → {@link PackConfig}）。
 *
 * <p>声明在包根目录 {@code config-declarations.json} 的 {@code degradation} 配置里，
 * 全部选项是 {@code HOT} 档：每次读都走 {@code ConfigValue#get()}，所以游戏内改完
 * 下一次修复立即按新值算；<b>这里不缓存任何值</b>（缓存会把 HOT 降成 COLD）。
 *
 * <p>旧实现是 {@code ModConfigSpec} + 静态字段 + {@code onLoad} 回调；声明式配置接管后
 * 这些都没有了，包只需要在 {@code register()} 里 {@link #bind(PackConfig)} 一次。
 */
public final class DurabilityConfig {

    private static PackConfig config;

    private DurabilityConfig() {
    }

    /** 在 {@code DurabilityPack.register()} 里绑定 {@code context.config("degradation")}。 */
    public static void bind(PackConfig packConfig) {
        config = packConfig;
    }

    private static PackConfig require() {
        if (config == null) {
            throw new IllegalStateException("durability config not bound; DurabilityPack.register() must run first");
        }
        return config;
    }

    // ===== 全局默认值（每次现读，HOT） =====

    /** 经验修补：每修复 1 点耐久，按此概率把最大耐久 -1。 */
    public static double mendingChance() {
        return require().getDouble("mendingChance");
    }

    /** 铁砧：最大耐久减少量 = 修复量 × 此比例（至少 1）。 */
    public static double anvilRatio() {
        return require().getDouble("anvilRatio");
    }

    /** 合成台「相同物品合并」：最大耐久减少量 = 当前上限 × 此比例（至少 1）。 */
    public static double mergeLossRatio() {
        return require().getDouble("mergeLossRatio");
    }

    /** 合成台「相同物品合并」：最大耐久的地板 = 原始上限 × 此比例。 */
    public static double mergeFloorRatio() {
        return require().getDouble("mergeFloorRatio");
    }

    // ===== 按物品覆盖（现读现解析，事件频率低） =====

    public static Map<String, Double> mendingOverrides() {
        return parseOverrides(require().getStringList("mendingOverrides"));
    }

    public static Map<String, Double> anvilOverrides() {
        return parseOverrides(require().getStringList("anvilOverrides"));
    }

    /** 豁免物品：修复/合并时永不降最大耐久。 */
    public static Set<String> exemptItems() {
        return Set.copyOf(require().getStringList("exemptItems"));
    }

    /** {@code "modid:item=0.5"} → 0.0~1.0；坏条目静默跳过（不炸修复流程）。 */
    private static Map<String, Double> parseOverrides(List<String> raw) {
        Map<String, Double> parsed = new LinkedHashMap<>();
        for (String entry : raw) {
            if (entry == null || entry.isBlank()) {
                continue;
            }
            int eq = entry.indexOf('=');
            if (eq <= 0 || eq == entry.length() - 1) {
                continue;
            }
            String itemId = entry.substring(0, eq).trim();
            String value = entry.substring(eq + 1).trim();
            try {
                double parsedValue = Double.parseDouble(value);
                if (!Double.isNaN(parsedValue) && !Double.isInfinite(parsedValue)) {
                    parsed.put(itemId, Math.max(0.0, Math.min(1.0, parsedValue)));
                }
            } catch (NumberFormatException ignored) {
                // 坏条目留在配置里由人修，运行期不因为一条坏值中断整个修复流程
            }
        }
        return parsed;
    }
}
