package com.catoxide.catoxidesbattlerebuild.mixin;

import com.catoxide.catoxidesbattlerebuild.core.durability.DurabilityDegradationRegistry;
import com.catoxide.catoxidesbattlerebuild.core.durability.IDurabilityDegradationHandler;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 铁砧修复降级 mixin（主 mod 能力点）。
 *
 * <p>拦截 {@code AnvilMenu.createResult}（RETURN：结果槽刚算完），把处理委托给
 * durability contentpack 注册的 {@link IDurabilityDegradationHandler}；无处理器时放行。
 *
 * <p>两个判定在委派前做完（只查不写）：
 * <ul>
 *   <li><b>只处理服务端结算</b>：用 {@link ItemCombinerMenuAccessor} 取
 *       {@code ContainerLevelAccess} 的 {@code Level}，拿不到 {@code ServerLevel} 就返回
 *       （客户端预览不写组件，等服务端同步）；</li>
 *   <li><b>只处理真修复</b>：改名 / 只加附魔 / 换物品的结果不扣耐久 —— 由包里的
 *       handler 再按「同物品 + 修复量 &gt; 0」复查一遍。</li>
 * </ul>
 */
@Mixin(AnvilMenu.class)
public abstract class AnvilMenuMixin {

    @Inject(method = "createResult", at = @At("RETURN"))
    private void catoxides$onAnvilResult(CallbackInfo ci) {
        IDurabilityDegradationHandler handler = DurabilityDegradationRegistry.get();
        if (handler == null) {
            return;
        }
        AnvilMenu menu = (AnvilMenu) (Object) this;
        ItemStack result = menu.getSlot(2).getItem();
        ItemStack left = menu.getSlot(0).getItem();
        if (result.isEmpty() || left.isEmpty()) {
            return;
        }

        ServerLevel[] serverLevel = {null};
        ((ItemCombinerMenuAccessor) this).getAccess().execute((level, pos) -> {
            if (level instanceof ServerLevel sl) {
                serverLevel[0] = sl;
            }
        });
        if (serverLevel[0] == null) {
            return; // 客户端预览：以服务端结算为准
        }
        handler.processAnvilDegradation(result, left, serverLevel[0]);
    }
}
