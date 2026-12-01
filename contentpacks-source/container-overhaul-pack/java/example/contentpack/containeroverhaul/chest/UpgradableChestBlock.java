package example.contentpack.containeroverhaul.chest;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 可升级箱子的方块壳：只负责「创建方块实体 + 右键开菜单 + 破坏掉内容」。
 *
 * <p>方块实体实现 {@link MenuProvider}，所以 {@link BaseEntityBlock#getMenuProvider}
 * 原样返回它；打开的是原版 {@code ChestMenu.threeRows}（27 格），客户端仍是
 * {@code ChestScreen} —— 悬浮物品栏 / 布局层照常接。
 *
 * <p>首版没有朝向 / 盖子动画 / 双箱合并；视觉先给一个占位方块模型（见 assets）。
 */
public class UpgradableChestBlock extends BaseEntityBlock {

    public static final MapCodec<UpgradableChestBlock> CODEC = simpleCodec(UpgradableChestBlock::new);

    public UpgradableChestBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new UpgradableChestBlockEntity(pos, state);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                              Player player, BlockHitResult hit) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        MenuProvider provider = this.getMenuProvider(state, level, pos);
        if (provider != null) {
            player.openMenu(provider);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState,
                            boolean movedByPiston) {
        // 原版箱子同款：方块被换成别的方块时把内容物掉出来（同方块换状态不会重复掉）
        Containers.dropContentsOnDestroy(state, newState, level, pos);
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
