package example.contentpack.tech.compat;

import com.catoxide.catoxidesbattlerebuild.core.registry.DebugStickCompat;
import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;
import com.simibubi.create.foundation.block.IBE;
import example.contentpack.tech.network.ConverterOpenPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 应力 → 研究点转换机（Create 动力学方块）。
 * <p>{@code HORIZONTAL_FACING} 是<b>输出面</b>：输出面朝向研究台；轴从 FACING 的背面接入。
 * 用 {@link HorizontalKineticBlock} 而非 {@code DirectionalKineticBlock}，
 * 保证轴恒为水平（不出现朝上/朝下的放置）。
 * 只有背面有轴，所以整机不会把旋转继续传到输出侧。
 */
public class StressConverterBlock extends HorizontalKineticBlock
        implements IBE<StressConverterBlockEntity> {

    public StressConverterBlock(Properties properties) {
        super(properties);
    }

    /**
     * 放置时 FACING 取视线方向，而 Create 默认实现取的是它的反方向。
     * 模型的可视面（斜置主体、nixie 管）在 FACING 的反面，默认实现会把背板对着玩家；
     * 取视线方向后整机（模型、轴、研究台方向）一起转向，面向玩家的是可视面。
     */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(HORIZONTAL_FACING, context.getHorizontalDirection());
    }

    @Override
    public Direction.Axis getRotationAxis(BlockState state) {
        return state.getValue(HORIZONTAL_FACING).getAxis();
    }

    @Override
    public boolean hasShaftTowards(LevelReader world, BlockPos pos, BlockState state,
                                   Direction side) {
        return side == state.getValue(HORIZONTAL_FACING).getOpposite();
    }

    /** 空手右键打开状态界面（扳手等物品交互仍优先）。 */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        // 调试棒右键交给原版改状态（这里返回 SUCCESS 会吃掉右键，调试棒的 useOn 就轮不到）。
        if (DebugStickCompat.isDebugSticking(player, player.getMainHandItem())) {
            return InteractionResult.PASS;
        }
        if (level instanceof ServerLevel && player instanceof ServerPlayer serverPlayer) {
            PacketDistributor.sendToPlayer(serverPlayer, new ConverterOpenPayload(pos.immutable()));
        }
        return InteractionResult.SUCCESS;
    }

    /**
     * 返回渲染用的轴状态：朝向与转换器一致，轴从 HORIZONTAL_FACING 的背面接入。
     * 仅供客户端渲染使用，委托给 CreateStressCompat 使用已注册的 DeferredHolder。
     */
    public static BlockState getShaftStateForRender(BlockState converterState) {
        return CreateStressCompat.getShaftStateForRender(converterState);
    }

    @Override
    public Class<StressConverterBlockEntity> getBlockEntityClass() {
        return StressConverterBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends StressConverterBlockEntity> getBlockEntityType() {
        return CreateStressCompat.BLOCK_ENTITY.get();
    }
}
