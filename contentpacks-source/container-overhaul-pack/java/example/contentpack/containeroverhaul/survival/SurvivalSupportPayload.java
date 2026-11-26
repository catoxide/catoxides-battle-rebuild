package example.contentpack.containeroverhaul.survival;

import example.contentpack.containeroverhaul.ContainerOverhaulPack;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 服务端宣告「本包在服务端装着，可以开 {@code SurvivalMenu}」（S2C，无字段）。
 *
 * <p>登录时发一次；客户端收到后把 E 键改为「发开屏意图 + 等服务端开菜单」。
 * 没收到（纯净服务端）就保持本地屏，见 {@link SurvivalSupport}。
 */
public record SurvivalSupportPayload() implements CustomPacketPayload {

    public static final SurvivalSupportPayload INSTANCE = new SurvivalSupportPayload();

    public static final CustomPacketPayload.Type<SurvivalSupportPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(
                    ContainerOverhaulPack.ID, "survival_support"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SurvivalSupportPayload> STREAM_CODEC =
            StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}