package example.contentpack.gunsmith.network;

import com.catoxide.catoxidesbattlerebuild.CatoxidesBattleRebuildConstants;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** 客户端 → 服务端：把当前改装目标的枪拆回三件部件（弹药与配件一并弹出）。 */
public record GunsmithDisassemblePayload() implements CustomPacketPayload {

    public static final GunsmithDisassemblePayload INSTANCE = new GunsmithDisassemblePayload();

    public static final Type<GunsmithDisassemblePayload> TYPE = new Type<>(
            CatoxidesBattleRebuildConstants.id("gunsmith_disassemble"));

    public static final StreamCodec<RegistryFriendlyByteBuf, GunsmithDisassemblePayload> CODEC =
            StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
