package example.contentpack.gunsmith.network;

import com.catoxide.catoxidesbattlerebuild.CatoxidesBattleRebuildConstants;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端 → 服务端：用光标上的部件替换主手枪的一件，成品由组合表决定（歧义时带玩家选中的枪）。
 *
 * <p>{@code kind} 与菜单的组装槽同口径：0 枪身 / 1 枪管 / 2 枪机。
 */
public record GunsmithSwapPartPayload(int kind, ResourceLocation gunId) implements CustomPacketPayload {

    public static final Type<GunsmithSwapPartPayload> TYPE = new Type<>(
            CatoxidesBattleRebuildConstants.id("gunsmith_swap_part"));

    public static final StreamCodec<RegistryFriendlyByteBuf, GunsmithSwapPartPayload> CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, GunsmithSwapPartPayload::kind,
                    ResourceLocation.STREAM_CODEC, GunsmithSwapPartPayload::gunId,
                    (kind, gunId) -> new GunsmithSwapPartPayload(kind, gunId)
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
