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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 「保留」附魔的锻造配方：把 base 物品原样复制一份并附上 {@code container-overhaul-pack:keep}。
 *
 * <p>原版 {@code smithing_transform} 的 result 是固定 ItemStack，无法「保留输入的物品再改组件」，
 * 所以这里自己实现 {@link SmithingRecipe}。{@link net.minecraft.world.inventory.SmithingMenu}
 * 通过 {@code RecipeType.SMITHING} 收集配方并调用 {@link #assemble}，因此配方照样出现在
 * 原版锻造台里，不需要改菜单。
 *
 * <p>阶梯成本：{@code costs} 按顺序匹配 base，<b>第一个</b>命中的档位决定第三格要放什么。
 * 高档放前面、兜底放最后（例如高价值 → 下界合金锭，其余耐久物品 → 钻石）。
 * 已经带「保留」的物品不再匹配，避免白吞模板和材料。
 */
public final class KeepSmithingRecipe implements SmithingRecipe {

    private final Ingredient template;
    private final List<Cost> costs;

    public KeepSmithingRecipe(Ingredient template, List<Cost> costs) {
        this.template = template;
        this.costs = List.copyOf(costs);
    }

    /** 单档成本：命中 {@code base} 时，第三格必须是 {@code addition}。 */
    public record Cost(Ingredient base, Ingredient addition) {

        private static final Codec<Cost> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Ingredient.CODEC.fieldOf("base").forGetter(Cost::base),
                Ingredient.CODEC.fieldOf("addition").forGetter(Cost::addition)
        ).apply(instance, Cost::new));

        private static final StreamCodec<RegistryFriendlyByteBuf, Cost> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public Cost decode(RegistryFriendlyByteBuf buf) {
                Ingredient base = Ingredient.CONTENTS_STREAM_CODEC.decode(buf);
                Ingredient addition = Ingredient.CONTENTS_STREAM_CODEC.decode(buf);
                return new Cost(base, addition);
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buf, Cost cost) {
                Ingredient.CONTENTS_STREAM_CODEC.encode(buf, cost.base());
                Ingredient.CONTENTS_STREAM_CODEC.encode(buf, cost.addition());
            }
        };
    }

    private static final MapCodec<KeepSmithingRecipe> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Ingredient.CODEC.fieldOf("template").forGetter(KeepSmithingRecipe::template),
            Cost.CODEC.listOf().fieldOf("costs").forGetter(KeepSmithingRecipe::costs)
    ).apply(instance, KeepSmithingRecipe::new));

    private static final StreamCodec<RegistryFriendlyByteBuf, KeepSmithingRecipe> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public KeepSmithingRecipe decode(RegistryFriendlyByteBuf buf) {
            Ingredient template = Ingredient.CONTENTS_STREAM_CODEC.decode(buf);
            int count = buf.readVarInt();
            List<Cost> costs = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                costs.add(Cost.STREAM_CODEC.decode(buf));
            }
            return new KeepSmithingRecipe(template, costs);
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, KeepSmithingRecipe recipe) {
            Ingredient.CONTENTS_STREAM_CODEC.encode(buf, recipe.template);
            buf.writeVarInt(recipe.costs.size());
            for (Cost cost : recipe.costs) {
                Cost.STREAM_CODEC.encode(buf, cost);
            }
        }
    };

    public Ingredient template() {
        return this.template;
    }

    public List<Cost> costs() {
        return this.costs;
    }

    @Override
    public boolean matches(SmithingRecipeInput input, Level level) {
        if (input.base().isEmpty() || input.addition().isEmpty() || !this.template.test(input.template())) {
            return false;
        }
        // 已经带「保留」：再打一次只会白耗模板 + 材料，直接不匹配。
        if (Soulbound.hasKeep(input.base())) {
            return false;
        }
        Cost cost = costFor(input.base());
        return cost != null && cost.addition().test(input.addition());
    }

    @Override
    public ItemStack assemble(SmithingRecipeInput input, HolderLookup.Provider registries) {
        ItemStack result = input.base().copyWithCount(1);
        applyKeep(result, registries);
        return result;
    }

    @Override
    public ItemStack getResultItem(HolderLookup.Provider registries) {
        // 只用于配方展示：取第一档 base 的第一个物品做样例。
        for (Cost cost : this.costs) {
            for (ItemStack sample : cost.base().getItems()) {
                if (!sample.isEmpty()) {
                    ItemStack result = sample.copyWithCount(1);
                    applyKeep(result, registries);
                    return result;
                }
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    public boolean isTemplateIngredient(ItemStack stack) {
        return this.template.test(stack);
    }

    @Override
    public boolean isBaseIngredient(ItemStack stack) {
        for (Cost cost : this.costs) {
            if (cost.base().test(stack)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean isAdditionIngredient(ItemStack stack) {
        for (Cost cost : this.costs) {
            if (cost.addition().test(stack)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean isIncomplete() {
        if (this.template.hasNoItems() || this.costs.isEmpty()) {
            return true;
        }
        for (Cost cost : this.costs) {
            if (cost.base().hasNoItems() || cost.addition().hasNoItems()) {
                return true;
            }
        }
        return false;
    }

    @Override
    public NonNullList<Ingredient> getIngredients() {
        NonNullList<Ingredient> ingredients = NonNullList.create();
        ingredients.add(this.template);
        for (Cost cost : this.costs) {
            ingredients.add(cost.base());
            ingredients.add(cost.addition());
        }
        return ingredients;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return KeepSmithing.SERIALIZER.get();
    }

    /** 第一个命中的档位；都不命中返回 {@code null}。 */
    private Cost costFor(ItemStack base) {
        for (Cost cost : this.costs) {
            if (cost.base().test(base)) {
                return cost;
            }
        }
        return null;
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
