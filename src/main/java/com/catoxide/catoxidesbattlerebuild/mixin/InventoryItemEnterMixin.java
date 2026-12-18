package com.catoxide.catoxidesbattlerebuild.mixin;

import com.catoxide.catoxidesbattlerebuild.core.container.ContainerPolicies;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 玩家物品栏写入口通知：物品堆进入玩家物品栏（含护甲/副手槽）时通知各策略。
 *
 * <p>1.21.1 实证（javap {@code client-1.21.1-...-srg.jar}）：玩家主物品栏的
 * 一切写入都汇聚到 {@link Inventory#setItem(int, ItemStack)}——菜单点击/Shift/拖拽
 * 经 {@code Slot} → {@code Container#setItem}，拾取落地经
 * {@code ItemEntity#playerTouch → Inventory#add → addResource → setItem}，
 * {@code addResource} 的字节码也调用 {@code setItem}。所以这是唯一咽喉点。
 *
 * <p>R1：只做查询 + 委托（「进背包时摘掉来源标记」等规则住内容包，
 * 见 {@code IContainerPolicy#onItemEnteredPlayerInventory}）；
 * R3：注册表为空时无操作 = 原版行为。
 *
 * <p>无主跳过：启动自检等会用 {@code new Inventory(null)} 构造模拟背包并在
 * mod 加载期调 {@code setItem}（如 container-overhaul 的 SidePanelSelfTest），
 * 此时内容包的组件类型可能尚未注册（DeferredRegister unbound，get() 抛 NPE）。
 * 模拟背包没有玩家，也不存在「物品进入玩家物品栏」的语义，直接跳过。
 */
@Mixin(Inventory.class)
public abstract class InventoryItemEnterMixin {

    @Inject(method = "setItem", at = @At("HEAD"))
    private void catoxides$onItemEntered(int slot, ItemStack stack, CallbackInfo ci) {
        Inventory self = (Inventory) (Object) this;
        if (self.player == null) {
            return;
        }
        ContainerPolicies.onItemEnteredPlayerInventory(slot, stack);
    }
}