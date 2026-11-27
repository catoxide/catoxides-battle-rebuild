package example.contentpack.gunsmith.data;

import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 一把枪的部件树：部件 → 物品 id + 该部件承载的挂点 + 可选的部件侧视贴图。
 *
 * <p>{@code texture} 是 {@code assets/.../textures/...} 下的完整资源路径（带 {@code .png}）；
 * 有就按部件框拉伸绘制，没有就退回物品模型自身的贴图，再退回 16×16 物品图标。
 */
public record GunsmithTree(ResourceLocation gunId, String archetype, Map<String, Part> parts) {

    public record Part(String item, List<String> sockets, @Nullable ResourceLocation texture) {
        public Part {
            sockets = List.copyOf(sockets);
        }
    }

    public GunsmithTree {
        parts = Map.copyOf(parts);
    }

    public Optional<Part> part(String id) {
        return Optional.ofNullable(parts.get(id));
    }

    public Optional<String> hostOf(String socketName) {
        for (Map.Entry<String, Part> entry : parts.entrySet()) {
            if (entry.getValue().sockets().contains(socketName)) {
                return Optional.of(entry.getKey());
            }
        }
        return Optional.empty();
    }
}
