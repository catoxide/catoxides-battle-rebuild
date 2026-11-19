package example.contentpack.tech.network;

import com.catoxide.catoxidesbattlerebuild.CatoxidesBattleRebuildConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 客户端 → 服务端：转换器界面开着时请求一次实时状态快照。 */
public record ConverterStateRequestPayload(BlockPos pos) implements CustomPacketPayload {

    public static final Type<ConverterStateRequestPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(
                    CatoxidesBattleRebuildConstants.MODID, "converter_state_request"));

    public static final StreamCodec<ByteBuf, ConverterStateRequestPayload> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, ConverterStateRequestPayload::pos,
            ConverterStateRequestPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
