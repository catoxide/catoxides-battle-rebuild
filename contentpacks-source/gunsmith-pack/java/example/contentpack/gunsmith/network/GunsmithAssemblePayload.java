package example.contentpack.gunsmith.network;

import com.catoxide.catoxidesbattlerebuild.CatoxidesBattleRebuildConstants;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 客户端 → 服务端：按当前三个部件请求组装成指定枪（歧义组合由屏上选）。 */
public record GunsmithAssemblePayload(ResourceLocation gunId) implements CustomPacketPayload {

    public static final Type<GunsmithAssemblePayload> TYPE = new Type<>(
            CatoxidesBattleRebuildConstants.id("gunsmith_assemble"));

    public static final StreamCodec<RegistryFriendlyByteBuf, GunsmithAssemblePayload> CODEC =
            StreamCodec.composite(
                    ResourceLocation.STREAM_CODEC, GunsmithAssemblePayload::gunId,
                    GunsmithAssemblePayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
