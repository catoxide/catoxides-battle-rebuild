package com.catoxide.catoxidesbattlerebuild.mixin;

import com.catoxide.catoxidesbattlerebuild.core.durability.DurabilityDegradationRegistry;
import com.catoxide.catoxidesbattlerebuild.core.durability.IDurabilityDegradationHandler;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 经验修补降级 mixin（主 mod 能力点）。
 *
 * <p>拦截 {@code EnchantmentHelper.modifyDurabilityToRepairFromXp}（RETURN），委托给
 * durability contentpack 注册的 {@link IDurabilityDegradationHandler}；无处理器时放行。
 *
 * <p>维修量按耐久项目口径算：{@code min(返回值, 修复前 damage)}。一次大经验球可能一次
 * 批准备修 N 点，但实际只修到「满」为止；旧实现直接把返回值传给 handler，会多扣。
 * RETURN 时调用方还没写回 damage，所以这里读到的仍是修复前值。
 */
@Mixin(net.minecraft.world.item.enchantment.EnchantmentHelper.class)
public abstract class EnchantmentHelperMixin {

    @Inject(method = "modifyDurabilityToRepairFromXp(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/item/ItemStack;I)I",
            at = @At("RETURN"))
    private static void catoxides$onMendingRepair(ServerLevel level, ItemStack stack, int repairAmount,
                                                  CallbackInfoReturnable<Integer> cir) {
        IDurabilityDegradationHandler handler = DurabilityDegradationRegistry.get();
        if (handler == null || level == null || stack.isEmpty()) {
            return;
        }
        int actualRepaired = Math.min(cir.getReturnValueI(), stack.getDamageValue());
        if (actualRepaired > 0) {
            handler.processMendingDegradation(stack, level, actualRepaired);
        }
    }
}
