package com.catoxide.catoxidesbattlerebuild.core.integration;

/**
 * 外部 mod 适配器：把某个 mod 暴露出来的能力翻译成我们的 attach 类型。
 *
 * <p>生命周期：包/核心在 {@code register()} 阶段调用 {@link ModAdapters#register(ModAdapter)}；
 * core 在「所有包 register() 之后、数据扫描之前」调用 {@link #registerAttachments()}，
 * 因此适配器注册的 attach 类型对 {@code blocks/*.json}、{@code items/*.json} 立即可见。
 *
 * <p>只在对应 mod 存在时激活（探针类优先，{@code ModList} 兜底），mod 缺席时静默跳过并记日志。
 * 适配器注册 attach 时应当同时 {@code ContentAttachments.declare(type, desc, modId)}，
 * 这样 CPE / 构建期能显示"该能力需要哪个 mod"。
 *
 * <p>实现示例（放在包代码里，用 compileOnly 依赖目标 mod）：
 * <pre>{@code
 * public final class QuarkAdapter implements ModAdapter {
 *     public String modId() { return "quark"; }
 *     public String probeClass() { return "org.violetmoon.quark.base.Quark"; }
 *     public void registerAttachments() {
 *         ContentAttachments.register("quark:variant_chest",
 *                 (props, ctx) -> VariantChests.create(props, ctx.arg("wood")));
 *         ContentAttachments.declare("quark:variant_chest", "Quark 变体箱子", "quark");
 *     }
 * }
 * }</pre>
 */
public interface ModAdapter {

    /** 目标 mod 的 modid（用于日志/清单/缺席提示）。 */
    String modId();

    /** 探针类全名：能加载 = mod 在场；为空时退回 {@code ModList}。 */
    default String probeClass() {
        return null;
    }

    /** 可选：版本窗口描述（仅日志/CPE 展示，不做强制校验）。 */
    default String versionRange() {
        return "";
    }

    /** 注册该 mod 能力对应的 attach 类型（只在 mod 存在时调用）。 */
    void registerAttachments();
}
