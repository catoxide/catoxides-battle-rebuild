package example.contentpack.gunsmith.data;

import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * 一把枪的 2D 图纸布局：画布尺寸、可选底图、部件框/爆炸位移、挂点屏幕坐标。
 *
 * <p>{@code background} 为空时屏幕先按约定找 {@code textures/gui/blueprint/<ns>/<path>.png}
 * 与 {@code blueprint/paper.png}，再退到程序化纸面 —— 换贴图不需要改 JSON。
 */
public record GunsmithLayout(int width, int height, @Nullable ResourceLocation background,
                             Map<String, PartBox> parts, Map<String, Socket> sockets) {

    public record PartBox(int x, int y, int w, int h, int explodeX, int explodeY) {
    }

    public record Socket(String part, int x, int y) {
    }

    public GunsmithLayout {
        parts = Map.copyOf(parts);
        sockets = Map.copyOf(sockets);
    }
}
