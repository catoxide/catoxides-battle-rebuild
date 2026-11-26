package example.contentpack.containeroverhaul.survival;

import example.contentpack.containeroverhaul.ContainerOverhaulPack;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 「打开生存菜单」的意图（C2S，无字段）。
 *
 * <p>客户端只发意图：解锁判定与开菜单都在服务端（{@link SurvivalMenuNetwork}）。
 * 只在服务端宣告过支持（{@link SurvivalSupport}）之后才发，所以注册为 optional。
 */
public record SurvivalOpenPayload() implements CustomPacketPayload {

    public static final SurvivalOpenPayload INSTANCE = new SurvivalOpenPayload();

    public static final CustomPacketPayload.Type<SurvivalOpenPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(
                    ContainerOverhaulPack.ID, "survival_open"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SurvivalOpenPayload> STREAM_CODEC =
            StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}