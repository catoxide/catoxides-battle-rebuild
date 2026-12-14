package example.contentpack.tech;

import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.Property;

/** 研究台方块的定位与朝向查询（方块 id 以这里为准）。 */
public final class TechBlocks {

    public static final ResourceLocation RESEARCH_TABLE =
            ResourceLocation.fromNamespaceAndPath("tech_tree_pack", "research_table");

    private static Block cached;

    private TechBlocks() {
    }

    public static Block researchTable() {
        if (cached == null) {
            cached = BuiltInRegistries.BLOCK.getOptional(RESEARCH_TABLE).orElse(null);
        }
        return cached;
    }

    public static boolean isResearchTable(BlockState state) {
        Block block = researchTable();
        return block != null && state.is(block);
    }

    /** 研究台朝向（无 facing 参数时按北向处理）。 */
    public static Direction facing(BlockState state) {
        Property<?> property = state.getBlock().getStateDefinition().getProperty("facing");
        return property instanceof DirectionProperty facing ? state.getValue(facing) : Direction.NORTH;
    }
}
