package com.catoxide.catoxidesbattlerebuild.mixin;

import com.catoxide.catoxidesbattlerebuild.core.container.ContainerPolicies;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import javax.annotation.Nullable;

/**
 * 插入门槛（自动化路径）：漏斗/分配器/能力包装最终都会问 {@code Container#canPlaceItem}。
 *
 * <p>这里给随机战利品容器的基类补一个具体实现（该类原样继承接口默认值），
 * 具体规则仍由内容包策略决定；无策略时恒 {@code true}，与原版一致（R3）。
 *
 * <p>另带一个战利品生成通知钩子（{@link #catoxides$notifyLootGenerated}）：
 * 内容包在战利品落进容器时给物品打来源标记，「拿出来的能放回去」依赖它。
 */
@Mixin(RandomizableContainerBlockEntity.class)
public abstract class RandomizableContainerCanPlaceMixin {

    public boolean canPlaceItem(int slot, ItemStack stack) {
        return !ContainerPolicies.blocksInsertion((Container) (Object) this, slot, stack);
    }

    /**
     * {@code unpackLootTable} 完成后通知各策略（打来源标记等）。
     *
     * <p>注意触发方不限于「玩家打开」：任何读取容器的行为（漏斗取物等）都会
     * 调用它，所以必须挂在基类方法上而不是交互事件里。签名见官方映射
     * {@code RandomizableContainer#unpackLootTable(@Nullable Player)}。
     */
    @Inject(method = "unpackLootTable", at = @At("TAIL"))
    private void catoxides$notifyLootGenerated(@Nullable Player player, CallbackInfo ci) {
        ContainerPolicies.notifyLootGenerated((Container) (Object) this);
    }
}
