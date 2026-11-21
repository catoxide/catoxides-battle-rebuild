package com.catoxide.catoxidesbattlerebuild.core.contentpack;

import net.minecraft.world.item.Item;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;

/**
 * 客户端物品扩展注册器
 * <p>由主 mod 在 {@code RegisterClientExtensionsEvent} 中构造并传给
 * {@link ContentPack#registerClientItemExtensions(ClientItemExtensionRegistrar)}；
 * pack 在此给自己的物品挂 {@link IClientItemExtensions}（自定义 BEWLR 等），
 * 主 mod 无需知道 pack 的具体物品类。
 *
 * <p>仅应在 Dist.CLIENT 下调用（接口签名含客户端类，运行时服务端不会触及）。
 */
public interface ClientItemExtensionRegistrar {

    /**
     * 给一个物品挂客户端扩展。
     * <p>同一物品重复注册会由原版事件抛异常，唯一性由 pack 自行保证。
     *
     * @param item       目标物品（pack 可用 {@code ContentHolders.item(id).get()} 取）
     * @param extensions 客户端扩展
     */
    void register(Item item, IClientItemExtensions extensions);
}
