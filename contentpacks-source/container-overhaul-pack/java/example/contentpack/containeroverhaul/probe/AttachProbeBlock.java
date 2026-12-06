package example.contentpack.containeroverhaul.probe;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * attach 探针：最小样例，证明「数据定义方块（blocks/probe.json）+ Java 能力（CCoh:probe）」这条链路。
 *
 * <p>右键会在聊天栏打一行 {@code attach ok: <pos>}；方块参数（硬度/工具/掉落）全部来自 JSON。
 * 链路验证通过后，可升级箱子就按同样的方式迁移（见 {@code blocks/chest.json} 计划）。
 */
public class AttachProbeBlock extends Block {

    public AttachProbeBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                              Player player, BlockHitResult hit) {
        if (!level.isClientSide) {
            player.displayClientMessage(Component.literal("attach ok: " + pos.toShortString()), false);
        }
        return InteractionResult.SUCCESS;
    }
}
