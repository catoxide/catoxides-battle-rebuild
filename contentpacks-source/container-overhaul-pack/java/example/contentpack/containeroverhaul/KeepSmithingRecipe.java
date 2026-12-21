package example.contentpack.containeroverhaul;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 「保留」附魔的锻造配方：把 base 物品原样复制一份并附上 {@code container-overhaul-pack:keep}。
 *
 * <p>原版 {@code smithing_transform} 的 result 是固定 ItemStack，无法「保留输入的物品再改组件」，
 * 所以这里自己实现 {@link SmithingRecipe}。{@link net.minecraft.world.inventory.SmithingMenu}
 * 通过 {@code RecipeType.SMITHING} 收集配方并调用 {@link #assemble}，因此配方照样出现在
 * 原版锻造台里，不需要改菜单。
 *
 * <p><b>材料规则（2026-12-20 重做，D7）</b>：第三格要放什么不再由配方 JSON 静态写死，
 * 而是 {@link KeepMaterialRules} <b>运行时抓活配方注册表</b>现算——base 物品第一层配方里
 * 价值最高的金属锭 ＞ 价值最高的通用材料 ＞ 兜底（默认钻石）。被删/被换原料/死引用/KubeJS
 * 动态改动的配方天然排除（活注册表里没有或已是改后形态）。资格由 {@code base} 标签把住
 * （工具/装备/饰品；当前 = {@code container-overhaul-pack:keep_base}，内容 = 全部耐久可附魔物品）。
 *
 * <p>已经带「保留」的物品不再匹配，避免白吞模板和材料。
 *
 * <p>缓存纪律：{@link #recipeCache} 按物品存「产出它的第一层配方列表」，
 * 挂在配方实例上——datapack reload 会重建配方实例，缓存随之作废，不需要手动失效。
 * 价值表是 HOT 配置，每次 matches 现读（选择步骤便宜，贵的那步已被缓存挡住）。
 */
public final class KeepSmithingRecipe implements SmithingRecipe {

    private final Ingredient template;
    private final Ingredient base;

    /** item → 产出该物品的第一层配方列表（懒收集；配方实例随 reload 重建 = 缓存自然失效）。 */
    private final Map<Item, List<Recipe<?>>> recipeCache = new HashMap<>();

    public KeepSmithingRecipe(Ingredient template, Ingredient base) {
        this.template = template;
        this.base = base;
    }

    private static final MapCodec<KeepSmithingRecipe> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Ingredient.CODEC.fieldOf("template").forGetter(KeepSmithingRecipe::template),
            Ingredient.CODEC.fieldOf("base").forGetter(KeepSmithingRecipe::base)
    ).apply(instance, KeepSmithingRecipe::new));

    private static final StreamCodec<RegistryFriendlyByteBuf, KeepSmithingRecipe> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public KeepSmithingRecipe decode(RegistryFriendlyByteBuf buf) {
            Ingredient template = Ingredient.CONTENTS_STREAM_CODEC.decode(buf);
            Ingredient base = Ingredient.CONTENTS_STREAM_CODEC.decode(buf);
            return new KeepSmithingRecipe(template, base);
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, KeepSmithingRecipe recipe) {
            Ingredient.CONTENTS_STREAM_CODEC.encode(buf, recipe.template);
            Ingredient.CONTENTS_STREAM_CODEC.encode(buf, recipe.base);
        }
    };

    public Ingredient template() {
        return this.template;
    }

    public Ingredient base() {
        return this.base;
    }

    @Override
    public boolean matches(SmithingRecipeInput input, Level level) {
        if (input.base().isEmpty() || input.addition().isEmpty() || !this.template.test(input.template())) {
            return false;
        }
        Optional<ItemStack> required = hintFor(input.base(), level);
        return required.isPresent() && required.get().getItem() == input.addition().getItem();
    }

    /**
     * 客户端提示入口（2026-12-21，人拍板：锻造台屏幕叠加）：base 物品有资格且没带保留时，
     * 返回第三格必须放的材料；不资格/已保留/空物品返回 empty。
     *
     * <p>与 {@link #matches} 同一套资格判定、同一份配方缓存、同一套价值表——提示与真实
     * 判定永远一致（不会出现「提示说放铁锭、实际要钻石」）。客户端渲染器见
     * {@code client/SmithingKeepHintRenderer}。
     */
    public Optional<ItemStack> hintFor(ItemStack base, Level level) {
        if (base.isEmpty() || !this.base.test(base) || Soulbound.hasKeep(base)) {
            return Optional.empty();
        }
        return KeepMaterialRules.requiredAddition(producingRecipesFor(base.getItem(), level));
    }

    private List<Recipe<?>> producingRecipesFor(Item item, Level level) {
        return recipeCache.computeIfAbsent(item,
                key -> {
                    List<Recipe<?>> collected = new ArrayList<>();
                    KeepMaterialRules.collectProducingRecipes(key, level, collected);
                    return collected;
                });
    }

    @Override
    public ItemStack assemble(SmithingRecipeInput input, HolderLookup.Provider registries) {
        ItemStack result = input.base().copyWithCount(1);
        applyKeep(result, registries);
        return result;
    }

    @Override
    public ItemStack getResultItem(HolderLookup.Provider registries) {
        // 动态材料规则没有「固定样例产物」：第三格材料随 base 物品的配方而变。
        // 只用于配方展示的地方拿 EMPTY（本配方不进配方书，展示面为零）。
        return ItemStack.EMPTY;
    }

    @Override
    public boolean isTemplateIngredient(ItemStack stack) {
        return this.template.test(stack);
    }

    @Override
    public boolean isBaseIngredient(ItemStack stack) {
        return this.base.test(stack);
    }

    @Override
    public boolean isAdditionIngredient(ItemStack stack) {
        // 材料是运行时算的：凡是「可能是合法第三格」的物品（价值表全体 + 兜底）都认。
        return KeepMaterialRules.isPossibleAddition(stack);
    }

    @Override
    public boolean isIncomplete() {
        return this.template.hasNoItems() || this.base.hasNoItems();
    }

    @Override
    public NonNullList<Ingredient> getIngredients() {
        // 动态材料列不全（随 base 物品变），只列固定的模板 + 资格两样。
        NonNullList<Ingredient> ingredients = NonNullList.create();
        ingredients.add(this.template);
        ingredients.add(this.base);
        return ingredients;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return KeepSmithing.SERIALIZER.get();
    }

    /** 把「保留」附魔写进物品；附魔未注册时保持原样（{@link Soulbound} 已在开服时响亮报错）。 */
    private static void applyKeep(ItemStack stack, HolderLookup.Provider registries) {
        Optional<Holder.Reference<Enchantment>> keep =
                registries.lookupOrThrow(Registries.ENCHANTMENT).get(Soulbound.KEEP_KEY);
        keep.ifPresent(holder -> EnchantmentHelper.updateEnchantments(stack,
                enchantments -> enchantments.set(holder, 1)));
    }

    public static final class Serializer implements RecipeSerializer<KeepSmithingRecipe> {
        @Override
        public MapCodec<KeepSmithingRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, KeepSmithingRecipe> streamCodec() {
            return STREAM_CODEC;
        }
    }
}
