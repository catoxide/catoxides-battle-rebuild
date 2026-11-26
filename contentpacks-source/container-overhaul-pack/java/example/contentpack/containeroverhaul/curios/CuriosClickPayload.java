package example.contentpack.containeroverhaul.curios;

import example.contentpack.containeroverhaul.ContainerOverhaulPack;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 功能区虚拟槽的点击意图（C2S）：槽标识 + 标识内序号 + 鼠标键。
 *
 * <p>V2 的口径：物品数据仍走原版菜单 / Curios 自己的同步包；只有「点击」这一件事需要自定义
 * 包里带三个字段，服务端拿到后委托 {@code ICuriosItemHandler}（{@link CuriosAccess#click}）。
 */
public record CuriosClickPayload(String identifier, int index, int button) implements CustomPacketPayload {

    public static final Type<CuriosClickPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ContainerOverhaulPack.ID, "curio_click"));

    public static final StreamCodec<RegistryFriendlyByteBuf, CuriosClickPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8, CuriosClickPayload::identifier,
                    ByteBufCodecs.VAR_INT, CuriosClickPayload::index,
                    ByteBufCodecs.VAR_INT, CuriosClickPayload::button,
                    CuriosClickPayload::new);

    @Override
    public Type<CuriosClickPayload> type() {
        return TYPE;
    }
}
