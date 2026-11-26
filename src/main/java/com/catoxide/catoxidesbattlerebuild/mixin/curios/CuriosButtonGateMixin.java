package com.catoxide.catoxidesbattlerebuild.mixin.curios;

import com.catoxide.catoxidesbattlerebuild.core.ui.CuriosUiGate;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 取消物品栏上的 Curios 按钮。
 *
 * <p>Curios 的 {@code GuiEventHandler#onInventoryGuiInit} 对 {@code InventoryScreen} /
 * {@code CreativeModeInventoryScreen} 各加一个按钮；我们的物品栏屏是 {@code InventoryScreen}
 * 子类，会被命中。开关是 core 的 {@link CuriosUiGate}（内容包接管时置位），
 * 方法体只查询、不引包类。
 */
@Mixin(targets = "top.theillusivec4.curios.client.gui.GuiEventHandler")
public abstract class CuriosButtonGateMixin {

    @Inject(method = "onInventoryGuiInit", at = @At("HEAD"), cancellable = true)
    private void catoxides$gateInventoryButton(ScreenEvent.Init.Post event, CallbackInfo ci) {
        if (CuriosUiGate.enabled()) {
            ci.cancel();
        }
    }
}
