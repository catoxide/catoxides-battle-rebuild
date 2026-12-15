package example.contentpack.biomepreview.network;

import com.catoxide.catoxidesbattlerebuild.CatoxidesBattleRebuildConstants;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 服务端 → 客户端：群系预览的加载模式（全图预载开/关）。
 *
 * <p>两个时机发送：管理员用 {@code /biomepreview mode} 切换后广播给所有在线玩家；
 * 玩家进世界时单发（{@code MapV2Pack} 的登录钩子），让切换之后才加入的玩家也知道
 * 当前模式。客户端存进 {@code MapBiomeClientSource} 的 {@code fullMapMode}，
 * 地图图层的节点请求范围随之在「视口 3×3」与「全半径圆盘」之间切换。
 *
 * <p>模式是服务器全局的（预测区域本来就是按世界共享/固化的数据），不分玩家。
 */
public record BiomePreviewModePayload(boolean fullMap) implements CustomPacketPayload {

    public static final Type<BiomePreviewModePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(
                    CatoxidesBattleRebuildConstants.MODID, "biome_preview_mode"));

    public static final StreamCodec<ByteBuf, BiomePreviewModePayload> CODEC =
            new StreamCodec<>() {
                @Override
                public BiomePreviewModePayload decode(ByteBuf buf) {
                    return new BiomePreviewModePayload(buf.readBoolean());
                }

                @Override
                public void encode(ByteBuf buf, BiomePreviewModePayload payload) {
                    buf.writeBoolean(payload.fullMap());
                }
            };

    @Override
    public Type<BiomePreviewModePayload> type() {
        return TYPE;
    }
}