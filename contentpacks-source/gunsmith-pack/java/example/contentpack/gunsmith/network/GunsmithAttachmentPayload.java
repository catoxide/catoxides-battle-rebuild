package example.contentpack.gunsmith.network;

import com.catoxide.catoxidesbattlerebuild.CatoxidesBattleRebuildConstants;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * 客户端 → 服务端：装上/卸下主手枪的某个挂点配件。
 *
 * <p>装：新配件从光标栈里扣一件；卸：旧配件退回回收槽/背包。类型用枚举名传，
 * 不传序号 —— TaCZ 升级时枚举顺序变了也不会串类型。
 */
public record GunsmithAttachmentPayload(int action, String attachmentType) implements CustomPacketPayload {

    public static final int INSTALL = 0;
    public static final int UNLOAD = 1;

    public static final Type<GunsmithAttachmentPayload> TYPE = new Type<>(
            CatoxidesBattleRebuildConstants.id("gunsmith_attachment"));

    public static final StreamCodec<RegistryFriendlyByteBuf, GunsmithAttachmentPayload> CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, GunsmithAttachmentPayload::action,
                    ByteBufCodecs.stringUtf8(32), GunsmithAttachmentPayload::attachmentType,
                    GunsmithAttachmentPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
