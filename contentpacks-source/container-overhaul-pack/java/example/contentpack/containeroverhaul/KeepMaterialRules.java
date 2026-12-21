package example.contentpack.containeroverhaul;

import com.catoxide.catoxidesbattlerebuild.core.config.PackConfig;
import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 「保留」材料规则（D7，2026-12-20 人拍板）：<b>运行时抓活配方注册表</b>定「该物品配方里价值最高的材料」。
 *
 * <p>优先级：配方里价值最高的<b>金属锭</b> ＞ 价值最高的<b>通用材料</b> ＞ 兜底（默认钻石）。
 * 物品没有任何可用配方（枪、loot-only 物品等）直接走兜底。
 *
 * <p>为什么运行时而不是离线静态 tag：
 * <ul>
 *   <li>被 core {@code RecipeManagerMixin}/{@code RecipeJsonRewrites} 删掉/换过原料的配方、
 *       死引用配方、KubeJS 动态增删——活注册表里要么没有、要么已是改后形态，
 *       抓到的就是「真正生效」的配方（人：「我们还需要排除我们没有的配方」）；</li>
 *   <li>价值表是 HOT 配置：改值即时生效，不在包里缓存值（同 durability-pack 的纪律）。</li>
 * </ul>
 *
 * <p>范围：只查物品<b>自身第一层</b>的配方——{@link RecipeType#CRAFTING}（有序/无序合成）+
 * {@link RecipeType#SMITHING}（锻造升级，如 下界合金剑=下界合金锭+钻石剑）。
 * <b>不</b>递归追溯升级链（cursium 靴的 base 是下界合金靴，不往下查）；create 系
 * processing 配方不在 CRAFTING 类型里，不计（两条都是 2026-12-20 细则 b/c 的建议口径）。
 *
 * <p><b>材料试探的双机制</b>（21.1.241 API 实证，javap）：
 * <ul>
 *   <li>合成配方：{@link Recipe#getIngredients()} 有材料列表（Shaped/Shapeless 都覆写）；</li>
 *   <li>锻造配方：{@code SmithingTransformRecipe} <b>不</b>覆写 getIngredients()（default 返回空），
 *       但 {@link SmithingRecipe#isBaseIngredient}/{@link SmithingRecipe#isAdditionIngredient}
 *       是公开方法、逐字段 test——拿价值表条目反着试探即可。</li>
 * </ul>
 * 两条路都只用公开 API，不需要 reflection / mixin。
 *
 * <p>价值表条目格式 {@code "ns:item=数值"}；<b>未注册的物品条目静默跳过</b>
 * （这就是「排除我们没有的」的物品级排除——mod 移除后表里残留的 id 不会炸锻造台）。
 * 坏条目（格式错/数值错）同样跳过，与 {@code DurabilityConfig.parseOverrides} 同口径。
 */
public final class KeepMaterialRules {

    private static final String TAG = "KeepMaterialRules";

    private static PackConfig config;

    private KeepMaterialRules() {
    }

    /** 在 {@code ContainerOverhaulPack.register()} 里绑定 {@code context.config("keep_materials")}。 */
    public static void bind(PackConfig packConfig) {
        config = packConfig;
    }

    private static PackConfig require() {
        if (config == null) {
            throw new IllegalStateException(
                    "keep_materials config not bound; ContainerOverhaulPack.register() must run first");
        }
        return config;
    }

    /** 价值表条目：物品 + 价值（越大越值钱）。 */
    private record Entry(Item item, int value) {
    }

    /**
     * 收集「产出该物品的第一层配方」（合成 + 锻造）。贵的一步，由
     * {@link KeepSmithingRecipe} 按物品缓存（配方实例随 reload 重建 = 缓存自然失效）。
     */
    public static void collectProducingRecipes(Item item, Level level, List<Recipe<?>> out) {
        collectFrom(level, RecipeType.CRAFTING, item, out);
        collectFrom(level, RecipeType.SMITHING, item, out);
    }

    private static <I extends RecipeInput, C extends Recipe<I>> void collectFrom(Level level, RecipeType<C> type,
                                                                                 Item item, List<Recipe<?>> out) {
        for (RecipeHolder<C> holder : level.getRecipeManager().getAllRecipesFor(type)) {
            C recipe = holder.value();
            if (recipe.getResultItem(level.registryAccess()).is(item)) {
                out.add(recipe);
            }
        }
    }

    /**
     * 第三格必须放的材料：从「产出该物品的第一层配方」里选价值最高的表内材料。
     *
     * <p>价值表每次现读（HOT）；配方列表是调用方缓存好的，这里只做便宜的试探与选择。
     */
    public static Optional<ItemStack> requiredAddition(List<Recipe<?>> recipes) {
        PackConfig cfg = require();
        List<Entry> ingots = parseTable(cfg.getStringList("ingotValues"));
        List<Entry> generics = parseTable(cfg.getStringList("genericValues"));
        if (ingots.isEmpty() && generics.isEmpty()) {
            LogManager.serverError(TAG, "价值表为空（ingotValues/genericValues 都没解析出有效条目）——按兜底走");
        }

        // 哪些表内物品真的出现在配方里（合成：getIngredients 正查；锻造：isBase/isAddition 反查）
        Set<Item> present = new HashSet<>();
        for (Recipe<?> recipe : recipes) {
            if (recipe instanceof SmithingRecipe smithing) {
                for (Entry entry : ingots) {
                    ItemStack probe = new ItemStack(entry.item());
                    if (smithing.isBaseIngredient(probe) || smithing.isAdditionIngredient(probe)) {
                        present.add(entry.item());
                    }
                }
                for (Entry entry : generics) {
                    ItemStack probe = new ItemStack(entry.item());
                    if (smithing.isBaseIngredient(probe) || smithing.isAdditionIngredient(probe)) {
                        present.add(entry.item());
                    }
                }
            } else {
                for (Ingredient ingredient : recipe.getIngredients()) {
                    for (Entry entry : ingots) {
                        if (ingredient.test(new ItemStack(entry.item()))) {
                            present.add(entry.item());
                        }
                    }
                    for (Entry entry : generics) {
                        if (ingredient.test(new ItemStack(entry.item()))) {
                            present.add(entry.item());
                        }
                    }
                }
            }
        }

        Entry bestIngot = null;
        for (Entry entry : ingots) {
            if (present.contains(entry.item())
                    && (bestIngot == null || entry.value() > bestIngot.value())) {
                bestIngot = entry;
            }
        }
        if (bestIngot != null) {
            return Optional.of(new ItemStack(bestIngot.item()));
        }

        Entry bestGeneric = null;
        for (Entry entry : generics) {
            if (present.contains(entry.item())
                    && (bestGeneric == null || entry.value() > bestGeneric.value())) {
                bestGeneric = entry;
            }
        }
        if (bestGeneric != null) {
            return Optional.of(new ItemStack(bestGeneric.item()));
        }

        Item fallback = itemById(cfg.getString("fallback"));
        if (fallback == null) {
            LogManager.serverError(TAG, "fallback 物品未注册：%s —— 按钻石兜底", cfg.getString("fallback"));
            return Optional.of(new ItemStack(Items.DIAMOND));
        }
        return Optional.of(new ItemStack(fallback));
    }

    /** 该物品是否可能是「合法的第三格材料」（价值表全体 + 兜底）——配方展示/放置校验用。 */
    public static boolean isPossibleAddition(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        PackConfig cfg = require();
        for (Entry entry : parseTable(cfg.getStringList("ingotValues"))) {
            if (entry.item() == stack.getItem()) {
                return true;
            }
        }
        for (Entry entry : parseTable(cfg.getStringList("genericValues"))) {
            if (entry.item() == stack.getItem()) {
                return true;
            }
        }
        Item fallback = itemById(cfg.getString("fallback"));
        return fallback != null && fallback == stack.getItem();
    }

    private static List<Entry> parseTable(List<String> raw) {
        List<Entry> out = new ArrayList<>();
        for (String entry : raw) {
            if (entry == null || entry.isBlank()) {
                continue;
            }
            int eq = entry.indexOf('=');
            if (eq <= 0 || eq == entry.length() - 1) {
                continue;
            }
            Item item = itemById(entry.substring(0, eq).trim());
            if (item == null) {
                continue; // 未注册的物品：排除我们没有的，静默跳过（同 durability 口径）
            }
            try {
                out.add(new Entry(item, Integer.parseInt(entry.substring(eq + 1).trim())));
            } catch (NumberFormatException ignored) {
                // 坏条目留在配置里由人修，运行期不因为一条坏值中断锻造
            }
        }
        return out;
    }

    private static Item itemById(String id) {
        ResourceLocation location = ResourceLocation.tryParse(id);
        if (location == null) {
            return null;
        }
        Item item = BuiltInRegistries.ITEM.get(location);
        return item == Items.AIR ? null : item;
    }
}
