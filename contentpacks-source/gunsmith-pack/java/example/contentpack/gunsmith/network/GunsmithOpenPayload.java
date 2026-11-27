package example.contentpack.gunsmith.network;

import com.catoxide.catoxidesbattlerebuild.CatoxidesBattleRebuildConstants;
import example.contentpack.gunsmith.GunsmithSource;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** 客户端 → 服务端：请求打开枪械图纸 UI。 */
public record GunsmithOpenPayload(int source) implements CustomPacketPayload {

    public static final Type<GunsmithOpenPayload> TYPE = new Type<>(
            CatoxidesBattleRebuildConstants.id("gunsmith_open"));

    public static final StreamCodec<ByteBuf, GunsmithOpenPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, GunsmithOpenPayload::source,
            GunsmithOpenPayload::new
    );

    public static GunsmithOpenPayload key() {
        return new GunsmithOpenPayload(GunsmithSource.KEY.ordinal());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
