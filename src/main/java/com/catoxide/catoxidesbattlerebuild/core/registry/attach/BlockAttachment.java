package com.catoxide.catoxidesbattlerebuild.core.registry.attach;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;

/**
 * 方块行为挂载点：由包注册一个 type，{@code blocks/<id>.json} 的 {@code attach} 里写这个 type，
 * 数据驱动的方块就会由这里的工厂产出（而不是 core 的默认 {@code DataDrivenBlock}）。
 *
 * <p>典型用途：可升级箱子（自定义 Block + 方块实体 + 菜单 + 渲染）。
 * 工厂拿到已经按 JSON 配好的 {@link BlockBehaviour.Properties}，以及 {@link AttachmentContext}
 * （状态参数、default、attach args），自己决定 Block 子类与状态定义。
 *
 * <p><b>约定</b>：工厂返回的 Block 必须自己调用 {@code registerDefaultState}（用
 * {@link AttachmentContext#declaredDefaults()} 里的 JSON default），否则 1.21.1 会按笛卡尔积首项取默认。
 *
 * <p>注册在包 {@code register()} 里：
 * <pre>{@code
 * ContentAttachments.register(
 *     ResourceLocation.fromNamespaceAndPath("coh", "upgradable_chest"),
 *     (props, ctx) -> new UpgradableChestBlock(props, ctx));
 * }</pre>
 */
@FunctionalInterface
public interface BlockAttachment {

    Block create(BlockBehaviour.Properties props, AttachmentContext ctx);
}
