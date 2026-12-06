package com.catoxide.catoxidesbattlerebuild.core.registry.attach;

import com.catoxide.catoxidesbattlerebuild.core.registry.BlockDefinition;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.properties.Property;

import java.util.List;
import java.util.Map;

/**
 * attach 工厂拿到的上下文：数据里的方块定义、包 id、attach 的 args，以及已经按 JSON 解析好的状态参数。
 *
 * <p>工厂应当用 {@link #stateProps()} / {@link #declaredDefaults()} 来建自己的 BlockState 定义，
 * 这样 {@code blocks/<id>.json} 里的 {@code properties} 仍然由编辑器统一管理。
 *
 * @param id               方块 id（namespace:id）
 * @param definition       解析后的方块定义
 * @param packId           提供该方块的包 id（用于日志/类加载）
 * @param args             attach 的 args（JSON 原始值统一转成字符串，用 {@link #intArg} 等取值）
 * @param stateProps       由 {@code properties} 生成的状态参数列表
 * @param declaredDefaults 参数名 → JSON default（交给方块自行决定默认状态）
 * @param blockEntityType  该方块的 BE 类型延迟引用；无 blockEntity 时为 {@code null}
 */
public record AttachmentContext(
        ResourceLocation id,
        BlockDefinition definition,
        String packId,
        Map<String, String> args,
        List<Property<?>> stateProps,
        Map<String, String> declaredDefaults,
        BlockEntityRef blockEntityType
) {

    public String arg(String key) {
        return args == null ? null : args.get(key);
    }

    public String arg(String key, String fallback) {
        String v = arg(key);
        return v == null || v.isEmpty() ? fallback : v;
    }

    public int intArg(String key, int fallback) {
        String v = arg(key);
        if (v == null || v.isEmpty()) {
            return fallback;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public boolean boolArg(String key, boolean fallback) {
        String v = arg(key);
        if (v == null || v.isEmpty()) {
            return fallback;
        }
        return Boolean.parseBoolean(v.trim());
    }
}
