package example.contentpack.devfeature;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.Map;

/**
 * 扫描高亮存储：{@code /lt scan}（服务端）写入「坐标 → ARGB 颜色」，
 * 客户端 {@link LootHighlightRenderer} 每帧读取并画线框。
 *
 * <p>单人存档里服务端命令与客户端渲染同属本包的 ChildFirstClassLoader，
 * 静态字段天然共享；多人游戏客户端 JVM 收不到这份状态（没有同步包），
 * 高亮只在单人生效——聊天输出不受影响。
 *
 * <p>带 dimension key 防止跨世界的过期高亮：渲染时 key 不匹配就跳过。
 */
public final class HighlightStore {

    /** 渲染上限（线框数），超出截断，防止超大半径扫描拖帧 */
    public static final int MAX_HIGHLIGHTS = 2000;

    private static volatile ResourceKey<Level> levelKey;
    private static volatile Map<BlockPos, Integer> highlights = Map.of();

    private HighlightStore() {
    }

    /** 服务端扫描后调用：整体替换上一次的高亮集合 */
    public static void set(ResourceKey<Level> key, Map<BlockPos, Integer> map) {
        levelKey = key;
        highlights = map;
    }

    public static void clear() {
        set(null, Map.of());
    }

    /** 客户端渲染时调用：dimension 不匹配（换了世界）返回 null */
    public static Map<BlockPos, Integer> get(ResourceKey<Level> key) {
        ResourceKey<Level> stored = levelKey;
        if (stored == null || !stored.equals(key)) {
            return null;
        }
        return highlights;
    }
}