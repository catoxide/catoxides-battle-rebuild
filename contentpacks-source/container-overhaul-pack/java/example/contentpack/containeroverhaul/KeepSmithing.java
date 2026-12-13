package example.contentpack.containeroverhaul;

import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 「保留」附魔的锻造获取途径：模板 + 阶梯材料。
 *
 * <p>附魔本体（{@code container-overhaul-pack:keep}）不可从附魔台/交易/战利品获得；
 * 唯一应用方式是锻造台里的自定义配方 {@link KeepSmithingRecipe}。配方按 base 物品
 * 命中<b>第一个</b> cost 档：高价值物品（下界合金装备 / 鞘翅 / 三叉戟 / 重锤）要下界合金锭，
 * 其余任意耐久物品要钻石。模板本身按原版一次性消耗。
 *
 * <p>本类只负责注册 recipe serializer；配方内容在
 * {@code data/container-overhaul-pack/recipe/keep_upgrade_smithing.json}，
 * 高档标签在 {@code data/container-overhaul-pack/tags/item/keep_cost/high.json}。
 */
public final class KeepSmithing {

    /** 模板物品 id（物品本体由 {@code items/keep_upgrade_smithing_template.json} 注册）。 */
    public static final ResourceLocation TEMPLATE_ID =
            ResourceLocation.fromNamespaceAndPath("sagittarius", "keep_upgrade_smithing_template");

    /** 自定义 serializer 的注册名，与 recipe JSON 的 {@code type} 一致。 */
    public static final ResourceLocation SERIALIZER_ID =
            ResourceLocation.fromNamespaceAndPath(ContainerOverhaulPack.ID, "keep_smithing");

    private static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, ContainerOverhaulPack.ID);

    public static final DeferredHolder<RecipeSerializer<?>, RecipeSerializer<KeepSmithingRecipe>> SERIALIZER =
            SERIALIZERS.register("keep_smithing", KeepSmithingRecipe.Serializer::new);

    private KeepSmithing() {
    }

    public static void register(IEventBus modBus) {
        SERIALIZERS.register(modBus);
        LogManager.serverInfo("KeepSmithing",
                "Keep enchantment smithing registered (template=%s, serializer=%s)", TEMPLATE_ID, SERIALIZER_ID);
    }
}
