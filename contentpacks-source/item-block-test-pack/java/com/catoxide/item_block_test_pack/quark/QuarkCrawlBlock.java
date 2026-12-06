package com.catoxide.item_block_test_pack.quark;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.violetmoon.quark.api.ICrawlSpaceBlock;

/**
 * Quark 适配器产出的方块：实现 {@link ICrawlSpaceBlock}，并且像 Quark 的
 * {@code HollowPillarBlock} 一样把形状改成"空心通道"——只实现接口是不够的，
 * 碰撞还是完整方块的话，玩家判定上"能爬"但物理上进不去（成就触发、人卡在外面）。
 *
 * <p>这里做一条沿 Z 轴（南北）的 16×16 空心隧道：四壁各 2px，中间 12×12 可通行。
 */
public class QuarkCrawlBlock extends Block implements ICrawlSpaceBlock {

    private static final VoxelShape TUNNEL = Shapes.or(
            Block.box(0, 0, 0, 2, 16, 16),
            Block.box(14, 0, 0, 16, 16, 16),
            Block.box(2, 14, 0, 14, 16, 16),
            Block.box(2, 0, 0, 14, 2, 16));

    public QuarkCrawlBlock(Properties properties) {
        super(properties);
    }

    @Override
    public boolean canCrawl(Level level, BlockState state, BlockPos pos, Direction direction) {
        return true;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return TUNNEL;
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return TUNNEL;
    }
}
