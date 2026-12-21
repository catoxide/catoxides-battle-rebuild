package example.contentpack.tech.network;

import com.catoxide.catoxidesbattlerebuild.CatoxidesBattleRebuildConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 客户端 → 服务端：打印模式按钮——交付槽扣 1 张纸，发该节点对应蓝图/钻头（服务端重校验解锁/纸/输出）。 */
public record TechPrintPayload(String nodeId, BlockPos pos) implements CustomPacketPayload {

    public static final Type<TechPrintPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(
                    CatoxidesBattleRebuildConstants.MODID, "tech_print"));

    public static final StreamCodec<ByteBuf, TechPrintPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, TechPrintPayload::nodeId,
            BlockPos.STREAM_CODEC, TechPrintPayload::pos,
            TechPrintPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
