package com.catoxide.catoxidesbattlerebuild.gametest;

import com.catoxide.catoxidesbattlerebuild.core.durability.DurabilityCapabilities;
import com.catoxide.catoxidesbattlerebuild.mixin.ItemCombinerMenuAccessor;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RepairItemRecipe;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;

import java.util.List;

/**
 * 可变耐久的显示链路回归测试（2026-11-30 条宽按原版上限算的事故）。
 *
 * <p>1.21.1 的耐久条不经过 {@code ItemStack.getMaxDamage()}：
 * {@code Item.getBarWidth/getBarColor} 直接调 {@code this.getMaxDamage(stack)}
 * （NeoForge {@code IItemExtension} 默认实现）。只在 {@code ItemStack.getMaxDamage}
 * 注入的旧 mixin 因此修不了条。本测试同时钉住：
 * <ol>
 *   <li>{@code custom_max_durability} 组件被 {@code item.getMaxDamage(stack)} 认；</li>
 *   <li>{@code ItemMaxDamageMixin} 真的覆盖了接口默认实现 —— 否则条宽会按原版上限算，
 *       变量上限耗尽时仍显示绿条。</li>
 * </ol>
 */
@GameTestHolder("catoxidesbattlerebuild")
public class DurabilityGameTest {

    @GameTest(timeoutTicks = 100)
    public void variableMaxDamageDrivesBar(GameTestHelper context) {
        ItemStack stack = new ItemStack(Items.DIAMOND_SWORD);
        int vanillaMax = stack.getItem().getMaxDamage(stack);
        int customMax = Math.max(1, vanillaMax / 3);
        stack.set(DurabilityCapabilities.CUSTOM_MAX_DURABILITY.get(), customMax);

        context.assertTrue(stack.getItem().getMaxDamage(stack) == customMax,
                "item.getMaxDamage(stack) must honor custom_max_durability");
        context.assertTrue(stack.getMaxDamage() == customMax,
                "stack.getMaxDamage() must honor custom_max_durability");

        // 条宽公式：round(13 - damage * 13 / max)。damage 到变量上限时应为 0 格。
        stack.set(DataComponents.DAMAGE, customMax);
        int barWidth = stack.getItem().getBarWidth(stack);
        context.assertTrue(barWidth == 0,
                "bar width must be 0 when damage reaches the variable max, got " + barWidth);
        context.succeed();
    }

    /**
     * 铁砧 mixin 要经 {@code ItemCombinerMenuAccessor} 取服务端 level（客户端预览不许写组件）。
     * 这里强制加载 {@code AnvilMenu} 并做接口强转：accessor 没应用 / 字段名写错时，
     * 这里会当场 ClassCastException，而不是等玩家第一次开铁砧才炸。
     */
    @GameTest(timeoutTicks = 100)
    public void anvilAccessorApplies(GameTestHelper context) {
        Player player = context.makeMockPlayer(GameType.SURVIVAL);
        AnvilMenu menu = new AnvilMenu(0, player.getInventory(), ContainerLevelAccess.NULL);
        context.assertTrue(((ItemCombinerMenuAccessor) menu).getAccess() != null,
                "ItemCombinerMenuAccessor must apply; the anvil mixin needs it to find the server level");
        context.succeed();
    }

    /**
     * 相同物品合并：两件不同 damage 的钻石剑 → 一件满耐久结果（不是原版的 +5% 耐久、
     * 保留诅咒、丢失全部自定义组件），最大耐久按当前上限扣 5%。
     */
    @GameTest(timeoutTicks = 100)
    public void sameItemMergeReplacesVanilla(GameTestHelper context) {
        ItemStack first = new ItemStack(Items.DIAMOND_SWORD);
        ItemStack second = new ItemStack(Items.DIAMOND_SWORD);
        first.setDamageValue(first.getMaxDamage() / 2);
        second.setDamageValue(second.getMaxDamage() - 1);
        CraftingInput input = CraftingInput.of(2, 1, List.of(first, second));

        RepairItemRecipe recipe = new RepairItemRecipe(CraftingBookCategory.MISC);
        context.assertTrue(recipe.matches(input, context.getLevel()),
                "two damaged same-item stacks must match the merge");
        ItemStack merged = recipe.assemble(input, context.getLevel().registryAccess());
        context.assertTrue(!merged.isEmpty(), "merge must produce a result");
        context.assertTrue(merged.getDamageValue() == 0, "merged item must be fully repaired");
        context.assertTrue(!merged.has(DataComponents.ENCHANTMENTS),
                "merged item must lose all enchantments");

        int vanillaMax = new ItemStack(Items.DIAMOND_SWORD).getMaxDamage();
        int expectedMax = vanillaMax - Math.max(1, (int) (vanillaMax * 0.05));
        context.assertTrue(merged.getMaxDamage() == expectedMax,
                "merged max must be vanilla - 5% (" + expectedMax + "), got " + merged.getMaxDamage());
        context.succeed();
    }
}
