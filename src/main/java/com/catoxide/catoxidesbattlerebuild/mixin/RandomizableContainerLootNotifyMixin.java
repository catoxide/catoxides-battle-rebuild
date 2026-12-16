package com.catoxide.catoxidesbattlerebuild.mixin;

import com.catoxide.catoxidesbattlerebuild.core.container.ContainerPolicies;
import net.minecraft.world.Container;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 战利品生成通知钩子：{@code unpackLootTable(Player)} 完成后通知各策略（打来源标记等）。
 *
 * <p>1.21.1 的官方映射里 {@code unpackLootTable(Player)} 是 {@link RandomizableContainer}
 * 接口的 default 方法，{@code RandomizableContainerBlockEntity} 并不声明它；
 * 注入到基类会报 {@code could not find any targets matching 'unpackLootTable'}（1214 实测
 * 启动崩溃）。因此必须 mixin 接口本身。
 *
 * <p>注意触发方不限于「玩家打开」：任何读取容器的行为（漏斗取物等）都会调用它。
 */
@Mixin(RandomizableContainer.class)
public interface RandomizableContainerLootNotifyMixin {

    @Inject(method = "unpackLootTable", at = @At("TAIL"))
    private void catoxides$notifyLootGenerated(Player player, CallbackInfo ci) {
        ContainerPolicies.notifyLootGenerated((Container) (Object) this);
    }
}
