package example.contentpack.tech;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * 研究台在存档里的存放键 = 维度 + 方块坐标。
 * <p>研究点、已解锁节点、解锁时刻与研究冷却都以它为键。台子的完整状态会随物品组件移动：
 * 拆掉时快照写进掉落的物品并清掉旧键，放下时从组件导入到新坐标；空白台子放下是新台子。
 */
public record TechTableKey(ResourceLocation dimension, BlockPos pos) {

    public static TechTableKey of(Level level, BlockPos pos) {
        return new TechTableKey(level.dimension().location(), pos.immutable());
    }
}
