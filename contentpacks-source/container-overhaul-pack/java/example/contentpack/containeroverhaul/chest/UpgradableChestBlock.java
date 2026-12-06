package example.contentpack.containeroverhaul.chest;

import com.mojang.serialization.MapCodec;
import com.catoxide.catoxidesbattlerebuild.core.registry.ContentHolders;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;

import java.util.function.Supplier;

/**
 * 可升级箱子的方块壳 —— <b>外形走木桶</b>（{@code FACING} / {@code OPEN}、桶的开合音效和
 * {@code barrel_open} 模型），不再用箱子的 {@code ChestRenderer} / 盖子动画。
 *
 * <p>方块实体实现 {@link MenuProvider}；右键打开自定义的 {@link UpgradableChestMenu}
 * （0 格起步 + 1 个只吃升级材料的槽）。放置时 {@code FACING} 朝玩家（木桶同款
 * {@link BlockPlaceContext#getNearestLookingDirection()} 取反），升级材料显示在朝向面。
 */
public class UpgradableChestBlock extends BaseEntityBlock {

    public static final MapCodec<UpgradableChestBlock> CODEC = simpleCodec(p -> new UpgradableChestBlock(p, null));
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    public static final BooleanProperty OPEN = BlockStateProperties.OPEN;
    /** 材质档位（0=未升级/煤 … 5=下界合金），与 {@link ChestTier#ordinal()} 一致；只用于选贴图。 */
    public static final IntegerProperty TIER = IntegerProperty.create("tier", 0, ChestTier.values().length - 1);
    /** 展示槽是否有物品：决定桶盖用「空槽」还是「带 12×12 展示框」的贴图。 */
    public static final BooleanProperty DISPLAY = BooleanProperty.create("display");

    /** 数据驱动注册出来的 BE 类型（attach 上下文给的延迟引用）。 */
    private final Supplier<BlockEntityType<?>> blockEntityType;

    public UpgradableChestBlock(Properties properties, Supplier<BlockEntityType<?>> blockEntityType) {
        super(properties);
        this.blockEntityType = blockEntityType != null ? blockEntityType
                : () -> ContentHolders.blockEntityType(UpgradableChests.CHEST_BE_ID).orElseThrow().get();
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(OPEN, Boolean.FALSE)
                .setValue(TIER, 0)
                .setValue(DISPLAY, Boolean.FALSE));
    }

    @Override
    public MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new UpgradableChestBlockEntity(this.blockEntityType.get(), pos, state);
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
        if (level.getBlockEntity(pos) instanceof UpgradableChestBlockEntity chest
                && player instanceof ServerPlayer serverPlayer) {
            chest.openFor(serverPlayer);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getBlockEntity(pos) instanceof UpgradableChestBlockEntity chest) {
            chest.recheckOpen();
        }
    }

    @Override
    protected boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        return AbstractContainerMenu.getRedstoneSignalFromBlockEntity(level.getBlockEntity(pos));
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, OPEN, TIER, DISPLAY);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        // 木桶同款：盖子（FACING 面）朝玩家
        return this.defaultBlockState().setValue(FACING, context.getNearestLookingDirection().getOpposite());
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState,
                            boolean movedByPiston) {
        // 只在方块被替换时掉展示物；开/关只改 OPEN，不是换方块，不能把展示物弹出来
        if (!state.is(newState.getBlock())
                && level.getBlockEntity(pos) instanceof UpgradableChestBlockEntity chest) {
            chest.dropDisplay();
        }
        // 原版箱子同款：方块被换成别的方块时把内容物掉出来（同方块换状态不会重复掉）
        Containers.dropContentsOnDestroy(state, newState, level, pos);
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
