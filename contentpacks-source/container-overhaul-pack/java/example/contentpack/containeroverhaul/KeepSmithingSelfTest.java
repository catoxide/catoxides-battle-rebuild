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
        ItemStack diamondSword = new ItemStack(Items.DIAMOND_SWORD);
        ItemStack diamond = new ItemStack(Items.DIAMOND);
        ItemStack netheriteSword = new ItemStack(Items.NETHERITE_SWORD);
        ItemStack netheriteIngot = new ItemStack(Items.NETHERITE_INGOT);

        // 兜底档：任意耐久物品 + 钻石
        check("diamond sword + diamond matches",
                recipe.matches(new SmithingRecipeInput(template, diamondSword, diamond), level));
        ItemStack kept = recipe.assemble(
                new SmithingRecipeInput(template, diamondSword.copy(), diamond), server.registryAccess());
        check("result keeps the base item type", kept.is(Items.DIAMOND_SWORD));
        check("result has the keep enchantment", Soulbound.hasKeep(kept));
        check("result is a single item", kept.getCount() == 1);

        // 高档：下界合金装备要下界合金锭；给钻石不匹配
        check("netherite sword + netherite ingot matches",
                recipe.matches(new SmithingRecipeInput(template, netheriteSword, netheriteIngot), level));
        check("netherite sword + diamond does NOT match",
                !recipe.matches(new SmithingRecipeInput(template, netheriteSword, diamond), level));

        // 已经带「保留」：不允许再打一次
        check("already-keep base does NOT match",
                !recipe.matches(new SmithingRecipeInput(template, kept, diamond), level));

        // 模板是必需格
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
                    "pack self-test OK: %d checks (tiers, keep component, already-keep guard)", checks);
        } else {
            LogManager.serverError(TAG, "FAILURES=%d / %d keep-smithing checks failed", failures, checks);
        }
    }
}
