package example.contentpack.tech.network;

import com.catoxide.catoxidesbattlerebuild.CatoxidesBattleRebuildConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端 → 服务端：设置 / 停止当前研究目标。
 * <p>{@code nodeId} 为空串表示停止研究；服务端重新校验台子、条件与解锁状态。
 */
public record TechResearchTargetPayload(String nodeId, BlockPos pos) implements CustomPacketPayload {

    public static final Type<TechResearchTargetPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(
                    CatoxidesBattleRebuildConstants.MODID, "tech_research_target"));

    public static final StreamCodec<ByteBuf, TechResearchTargetPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, TechResearchTargetPayload::nodeId,
            BlockPos.STREAM_CODEC, TechResearchTargetPayload::pos,
            TechResearchTargetPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
