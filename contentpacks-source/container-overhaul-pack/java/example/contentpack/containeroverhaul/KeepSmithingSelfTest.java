package example.contentpack.containeroverhaul;

import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.Optional;

/**
 * 「保留」锻造配方的开服自检：配方真的能从 data pack 里解开、真的能匹配、真的把附魔写上去。
 *
 * <p>数据阶段验证只能证明 recipe JSON 解析成功；{@code matches}/{@code assemble} 的语义
 * 没有别的地方会检查。这里在 {@link ServerStartedEvent}（datapack 已加载）做一次合成级断言，
 * 失败时打 {@code FAILURES=n} —— {@code scripts/validate-game.ps1} 的 data 阶段会直接红。
 *
 * <p>2026-12-20 重做（D7 运行时材料规则）后的断言面：
 * <ul>
 *   <li>合成配方路线：铁剑（配方材料=铁锭）要铁锭不要钻石；钻石剑（配方无锭、有钻石）要钻石；</li>
 *   <li><b>锻造配方路线</b>：下界合金剑 = 原版 smithing（下界合金锭+钻石剑）产物——
 *       这条同时验证「锻造配方的材料能用公开 API 试探到」（SmithingTransformRecipe 不覆写
 *       getIngredients()，走 isBaseIngredient/isAdditionIngredient 反查，运行时抓配方的前提）；</li>
 *   <li>兜底路线：鞘翅没有任何配方 → 钻石；</li>
 *   <li>资格路线： sticks（非耐久可附魔物品）不给打；</li>
 *   <li>老纪律：已带保留不再匹配、模板是必需格、产物是原物品+keep。</li>
 * </ul>
 */
public final class KeepSmithingSelfTest {

    private static final String TAG = "KeepSmithingSelfTest";
    private static final ResourceLocation RECIPE_ID =
            ResourceLocation.fromNamespaceAndPath(ContainerOverhaulPack.ID, "keep_upgrade_smithing");

    private static int checks;
    private static int failures;

    private KeepSmithingSelfTest() {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener(KeepSmithingSelfTest::onServerStarted);
    }

    private static void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        RecipeManager recipeManager = server.getRecipeManager();
        Optional<RecipeHolder<?>> holder = recipeManager.byKey(RECIPE_ID);
        if (holder.isEmpty()) {
            fail("recipe not loaded: " + RECIPE_ID);
            report();
            return;
        }
        if (!(holder.get().value() instanceof SmithingRecipe recipe)) {
            fail("recipe is not a SmithingRecipe: " + holder.get().value().getClass().getName());
            report();
            return;
        }

        Item templateItem = BuiltInRegistries.ITEM.get(KeepSmithing.TEMPLATE_ID);
        if (templateItem == Items.AIR) {
            fail("template item not registered: " + KeepSmithing.TEMPLATE_ID);
            report();
            return;
        }

        Level level = server.overworld();
        ItemStack template = new ItemStack(templateItem);
        ItemStack diamond = new ItemStack(Items.DIAMOND);
        ItemStack ironIngot = new ItemStack(Items.IRON_INGOT);

        // —— 合成配方路线：铁剑 = 1 铁锭 + 2 木棍 → 第三格要价值最高的锭 = 铁锭 ——
        ItemStack ironSword = new ItemStack(Items.IRON_SWORD);
        check("iron sword + iron ingot matches",
                recipe.matches(new SmithingRecipeInput(template, ironSword, ironIngot), level));
        check("iron sword + diamond does NOT match",
                !recipe.matches(new SmithingRecipeInput(template, ironSword, diamond), level));

        // —— 合成配方无锭：钻石剑 = 2 钻石 + 木棍 → 通用材料兜底到钻石 ——
        ItemStack diamondSword = new ItemStack(Items.DIAMOND_SWORD);
        check("diamond sword + diamond matches",
                recipe.matches(new SmithingRecipeInput(template, diamondSword, diamond), level));
        ItemStack kept = recipe.assemble(
                new SmithingRecipeInput(template, diamondSword.copy(), diamond), server.registryAccess());
        check("result keeps the base item type", kept.is(Items.DIAMOND_SWORD));
        check("result has the keep enchantment", Soulbound.hasKeep(kept));
        check("result is a single item", kept.getCount() == 1);

        // —— 锻造配方路线（运行时抓配方的关键验证）：下界合金剑 = 原版 smithing（下界合金锭+钻石剑）
        //    → 第三格要下界合金锭。这条挂了 = 锻造配方的材料试探（isBase/isAdditionIngredient）失效。 ——
        ItemStack netheriteSword = new ItemStack(Items.NETHERITE_SWORD);
        ItemStack netheriteIngot = new ItemStack(Items.NETHERITE_INGOT);
        check("netherite sword + netherite ingot matches",
                recipe.matches(new SmithingRecipeInput(template, netheriteSword, netheriteIngot), level));
        check("netherite sword + diamond does NOT match",
                !recipe.matches(new SmithingRecipeInput(template, netheriteSword, diamond), level));

        // —— 兜底路线：鞘翅没有任何合成/锻造配方 → 默认钻石 ——
        check("elytra (no recipe) + diamond matches",
                recipe.matches(new SmithingRecipeInput(template, new ItemStack(Items.ELYTRA), diamond), level));

        // —— 资格路线：木棍不是耐久可附魔物品，不给打 ——
        check("stick (not eligible) does NOT match",
                !recipe.matches(new SmithingRecipeInput(template, new ItemStack(Items.STICK), diamond), level));

        // —— 老纪律 ——
        check("already-keep base does NOT match",
                !recipe.matches(new SmithingRecipeInput(template, kept, diamond), level));
        check("missing template does NOT match",
                !recipe.matches(new SmithingRecipeInput(ItemStack.EMPTY, diamondSword, diamond), level));

        report();
    }

    private static void check(String what, boolean ok) {
        checks++;
        if (!ok) {
            fail(what);
        }
    }

    private static void fail(String what) {
        failures++;
        LogManager.serverError(TAG, "check failed: %s", what);
    }

    private static void report() {
        if (failures == 0) {
            LogManager.serverInfo(TAG,
                    "pack self-test OK: %d checks (runtime recipe materials, smithing route, fallback, eligibility, keep guard)",
                    checks);
        } else {
            LogManager.serverError(TAG, "FAILURES=%d / %d keep-smithing checks failed", failures, checks);
        }
    }
}
