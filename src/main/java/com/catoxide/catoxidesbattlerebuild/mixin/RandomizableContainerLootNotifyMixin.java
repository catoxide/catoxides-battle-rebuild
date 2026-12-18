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
 * <p>注意触发方不限于「玩家打开」：1.21.1 的 {@code RandomizableContainerBlockEntity#getItem}
 * <b>每次读取都无条件</b>调一次 {@code unpackLootTable(null)}（javap 实证），而接口的默认方法
 * 在容器已开箱（无战利品表）时立即 return。因此注入点不能用 {@code TAIL}——TAIL 在每次调用
 * 都触发（含空转 return），曾导致 container-overhaul 的 tagLootContents（经 getItem 读物品）
 * 与之互相递归、StackOverflowError（1214 实测 2026-12-17，漏斗 tick 触发）。
 * 注入到 {@code LootTable#fill} 之后 = 只有真正生成战利品的「已正确打开」路径才通知。
 */
@Mixin(RandomizableContainer.class)
public interface RandomizableContainerLootNotifyMixin {

    @Inject(
            method = "unpackLootTable",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/storage/loot/LootTable;fill(Lnet/minecraft/world/Container;Lnet/minecraft/world/level/storage/loot/LootParams;J)V",
                    shift = At.Shift.AFTER
            )
    )
    private void catoxides$notifyLootGenerated(Player player, CallbackInfo ci) {
        ContainerPolicies.notifyLootGenerated((Container) (Object) this);
    }
}
