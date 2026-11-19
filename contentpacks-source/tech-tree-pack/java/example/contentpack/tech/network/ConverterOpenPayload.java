package example.contentpack.tech.network;

import com.catoxide.catoxidesbattlerebuild.CatoxidesBattleRebuildConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 服务端 → 客户端：打开应力转换器界面。 */
public record ConverterOpenPayload(BlockPos pos) implements CustomPacketPayload {

    public static final Type<ConverterOpenPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(
                    CatoxidesBattleRebuildConstants.MODID, "converter_open"));

    public static final StreamCodec<ByteBuf, ConverterOpenPayload> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, ConverterOpenPayload::pos,
            ConverterOpenPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
