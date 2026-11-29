package example.contentpack.tech;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * 科技树节点（数据侧不可变蓝图）。
 *
 * @param page          所属页签 id（{@code techs/tree.json} 的 {@code pages}）
 * @param col/row       页内固定网格坐标 —— 界面按它摆放，不做自动布局
 * @param x/z           示意图方块坐标（可选）；给出时覆盖 col/row 定位
 * @param iconCustomData 图标物品的 {@code minecraft:custom_data}（可选，如 TACZ 的 GunId）
 * @param requirements  解锁条件（数据驱动，见 {@link TechRequirementEngine}）
 * @param visibleWhen   可见条件（空 = 始终可见；不满足时该节点不作为 UI 元素）
 * @param resetAfterTicks 解锁后经过多少 tick 自动回退为未解锁（0 = 不按时间重置）
 * @param resetWhen     满足这些条件时自动回退为未解锁（空 = 不按条件重置）
 * @param unlockTriggers 解锁时写入的自定义触发器
 * @param quest         是否给该节点生成一条个人任务（解锁即完成）
 * @param tier          研究物品 tier（0..5）：决定转换机最低转速与应力倍率
 * @param researchCost  解锁该节点需要的专属研究点（不通用；0 = 不需要点数）
 * @param researchItems 可作为研究进度交付的物品池（空 = 用树级 tier 映射）
 */
public record TechNode(
        String id,
        String title,
        String desc,
        String page,
        int col,
        int row,
        Integer x,
        Integer z,
        ResourceLocation icon,
        CompoundTag iconCustomData,
        List<TechRequirement> requirements,
        List<TechCost> costs,
        List<Reward> rewards,
        boolean quest,
        List<TechRequirement> visibleWhen,
        int resetAfterTicks,
        List<TechRequirement> resetWhen,
        List<String> unlockTriggers,
        int tier,
        int researchCost,
        List<ResourceLocation> researchItems
) {
    public record Reward(ResourceLocation item, int count) {
    }

    public TechNode {
        iconCustomData = iconCustomData == null ? null : iconCustomData.copy();
        requirements = List.copyOf(requirements);
        costs = List.copyOf(costs);
        rewards = List.copyOf(rewards);
        visibleWhen = List.copyOf(visibleWhen);
        resetWhen = List.copyOf(resetWhen);
        unlockTriggers = List.copyOf(unlockTriggers);
        tier = TechTiers.clamp(tier);
        researchCost = Math.max(0, researchCost);
        researchItems = researchItems == null ? List.of() : List.copyOf(researchItems);
    }
}
