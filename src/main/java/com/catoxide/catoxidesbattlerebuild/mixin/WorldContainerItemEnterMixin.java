package com.catoxide.catoxidesbattlerebuild.mixin;

import com.catoxide.catoxidesbattlerebuild.core.container.ContainerPolicies;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 世界方块容器写入口通知：物品堆写进任何方块容器时通知各策略。
 *
 * <p>靶点是 {@link BaseContainerBlockEntity#setItem(int, ItemStack)}——箱子/木桶/
 * 潜影盒/发射器等都继承这个基类实现（javap 实证 1.21.1：Chest/Barrel/ShulkerBox
 * 均未重写 setItem）；重写 setItem 的类（如漏斗）不经过本注入点，正好——
 * 「哪些容器算狭义容器」本来就该由策略用原版类白名单自决（见
 * {@code IContainerPolicy#onItemEnteredWorldContainer}），mod 容器与自动化方块
 * 一律忽略，core 不需要知道它们的语义。
 *
 * <p>R1：只做查询 + 委托；R3：注册表为空时无操作 = 原版行为。
 * 世界加载写 BE 数据走 {@code load}（直写物品列表、不经 setItem），与本钩子无关。
 */
@Mixin(BaseContainerBlockEntity.class)
public abstract class WorldContainerItemEnterMixin {

    @Inject(method = "setItem", at = @At("HEAD"))
    private void catoxides$onItemEntered(int slot, ItemStack stack, CallbackInfo ci) {
        ContainerPolicies.onItemEnteredWorldContainer(
                (BaseContainerBlockEntity) (Object) this, slot, stack);
    }
}