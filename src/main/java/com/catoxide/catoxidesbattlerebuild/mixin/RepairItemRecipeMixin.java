package com.catoxide.catoxidesbattlerebuild.mixin;

import com.catoxide.catoxidesbattlerebuild.core.durability.DurabilityDegradationRegistry;
import com.catoxide.catoxidesbattlerebuild.core.durability.IDurabilityDegradationHandler;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RepairItemRecipe;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 合成台「相同物品合并」mixin（主 mod 能力点）—— 整段取代原版 {@code RepairItemRecipe}。
 *
 * <p>原版只认<b>恰好 2 件</b>同物品受损件，结果用 {@code new ItemStack(item)} 重建：
 * 自定义组件（含 {@code custom_max_durability}）全丢，只保留诅咒附魔，还额外加 5% 耐久。
 * 耐久项目的合并逻辑（N 件同名受损件 → 一件、清掉全部附魔、最大耐久 -5%、下限 10%）
 * 由 durability contentpack 实现，本 mixin 只把 {@code matches}/{@code assemble}
 * 两个入口整体委托过去；无处理器时原版行为不变。
 *
 * <p>两个注入都在 HEAD 且 cancellable：命中处理器时原版方法体一行都不执行，
 * 所以不会再叠一层降级（旧版在 RETURN 再扣 craftingRatio 的逻辑已删除）。
 */
@Mixin(RepairItemRecipe.class)
public abstract class RepairItemRecipeMixin {

    @Inject(method = "matches", at = @At("HEAD"), cancellable = true)
    private void catoxides$mergeMatches(CraftingInput input, Level level,
                                        CallbackInfoReturnable<Boolean> cir) {
        IDurabilityDegradationHandler handler = DurabilityDegradationRegistry.get();
        if (handler != null) {
            cir.setReturnValue(handler.matchesCraftingMerge(input));
        }
    }

    @Inject(method = "assemble(Lnet/minecraft/world/item/crafting/CraftingInput;Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/world/item/ItemStack;",
            at = @At("HEAD"), cancellable = true)
    private void catoxides$mergeAssemble(CraftingInput input, HolderLookup.Provider provider,
                                         CallbackInfoReturnable<ItemStack> cir) {
        IDurabilityDegradationHandler handler = DurabilityDegradationRegistry.get();
        if (handler != null) {
            cir.setReturnValue(handler.assembleCraftingMerge(input));
        }
    }
}
