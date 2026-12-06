package com.catoxide.item_block_test_pack.quark;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.violetmoon.quark.api.ICrawlSpaceBlock;

/**
 * Quark 适配器产出的方块：实现 Quark 的 {@link ICrawlSpaceBlock}，
 * 于是数据定义的方块也能获得 Quark 的"1 格高空间可爬行"能力。
 */
public class QuarkCrawlBlock extends Block implements ICrawlSpaceBlock {

    public QuarkCrawlBlock(Properties properties) {
        super(properties);
    }

    @Override
    public boolean canCrawl(Level level, BlockState state, BlockPos pos, Direction direction) {
        return true;
    }
}
