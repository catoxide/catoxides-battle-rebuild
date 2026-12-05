package com.catoxide.catoxidesbattlerebuild.core.registry.attach;

import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * attach 类型注册表（core ↔ 包的开放接口）。
 *
 * <p>包在 {@code register()} 阶段注册自己的 attach type；数据驱动的 {@code blocks/<id>.json}
 * 用 {@code "attach": [{"type": "coh:upgradable_chest"}]} 引用它。
 * 未注册的类型不会让包加载失败：方块退回普通方块，并在预检 problems 里点名。
 *
 * <p>线程语义：只在包注册阶段写、注册完成后只读，用 {@link ConcurrentHashMap} 兜底。
 */
public final class ContentAttachments {

    private static final Map<ResourceLocation, BlockAttachment> REGISTRY = new ConcurrentHashMap<>();

    private ContentAttachments() {
    }

    /** 包侧注册入口。重复 type 以先注册者为准（第二个只记警告，不覆盖）。 */
    public static void register(ResourceLocation type, BlockAttachment factory) {
        if (type == null || factory == null) {
            return;
        }
        REGISTRY.putIfAbsent(type, factory);
    }

    /** 便捷重载：字符串写错时静默忽略（调用方应只写合法 id）。 */
    public static void register(String type, BlockAttachment factory) {
        ResourceLocation id = type == null ? null : ResourceLocation.tryParse(type);
        if (id != null) {
            register(id, factory);
        }
    }

    public static Optional<BlockAttachment> find(ResourceLocation type) {
        return type == null ? Optional.empty() : Optional.ofNullable(REGISTRY.get(type));
    }

    public static boolean isRegistered(ResourceLocation type) {
        return type != null && REGISTRY.containsKey(type);
    }

    /** 已注册的 type（CPE 导出清单/自检用）。 */
    public static java.util.Set<ResourceLocation> types() {
        return java.util.Set.copyOf(REGISTRY.keySet());
    }

    /** 仅测试/重载用。 */
    public static void clear() {
        REGISTRY.clear();
    }
}
