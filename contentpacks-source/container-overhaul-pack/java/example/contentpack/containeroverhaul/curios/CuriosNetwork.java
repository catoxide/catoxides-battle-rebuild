package example.contentpack.containeroverhaul.curios;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 功能区的唯一自定义包：点击意图（C2S）。
 *
 * <p>反方向不需要包：服务端改完 {@code ICuriosItemHandler} 后由 Curios 自己的 tick 检测发
 * {@code SPacketSyncStack}，carried 由原版菜单的 {@code broadcastChanges} 同步（Q11）。
 */
public final class CuriosNetwork {

    private CuriosNetwork() {
    }

    static void register(IEventBus modBus) {
        modBus.addListener(RegisterPayloadHandlersEvent.class, event ->
                event.registrar("1").optional()
                        .playToServer(CuriosClickPayload.TYPE, CuriosClickPayload.STREAM_CODEC,
                                CuriosNetwork::handleClick));
    }

    public static void sendClick(String identifier, int index, int button) {
        PacketDistributor.sendToServer(new CuriosClickPayload(identifier, index, button));
    }

    private static void handleClick(CuriosClickPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            if (payload.button() < 0 || payload.button() > 1
                    || payload.index() < 0 || payload.index() > 255
                    || payload.identifier().isEmpty() || payload.identifier().length() > 64) {
                return;
            }
            CuriosAccess.click(player, payload.identifier(), payload.index(), payload.button());
        });
    }
}
