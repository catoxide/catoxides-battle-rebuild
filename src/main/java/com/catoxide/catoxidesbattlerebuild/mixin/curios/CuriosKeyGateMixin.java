package com.catoxide.catoxidesbattlerebuild.mixin.curios;

import com.catoxide.catoxidesbattlerebuild.core.ui.CuriosUiGate;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 取消 Curios 的「打开 Curios 屏」按键（默认 G）。
 *
 * <p>Curios 在 {@code ClientEventHandler#onClientTick} 里消费自己的 {@code KeyMapping} 并发
 * {@code CPacketOpenCurios}；必须在客户端整段吞掉，否则服务端会真的 {@code openMenu}。
 * 开关是 core 的 {@link CuriosUiGate}（内容包接管时置位），方法体只查询、不引包类。
 *
 * <p>目标类按字符串写在 {@link Mixin#targets}：core 编译期不认识 Curios，
 * 缺席由 {@link CuriosMixinPlugin} 拦住。
 */
@Mixin(targets = "top.theillusivec4.curios.client.ClientEventHandler")
public abstract class CuriosKeyGateMixin {

    @Inject(method = "onClientTick", at = @At("HEAD"), cancellable = true)
    private void catoxides$gateOpenKey(ClientTickEvent.Post event, CallbackInfo ci) {
        if (CuriosUiGate.enabled()) {
            ci.cancel();
        }
    }
}
