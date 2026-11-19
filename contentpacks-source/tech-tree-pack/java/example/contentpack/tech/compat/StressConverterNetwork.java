package example.contentpack.tech.compat;

import example.contentpack.tech.client.StressConverterScreen;
import example.contentpack.tech.network.ConverterOpenPayload;
import example.contentpack.tech.network.ConverterStatePayload;
import example.contentpack.tech.network.ConverterStateRequestPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 转换器界面的网络包（只有装了 Create、本桥接类已加载时才注册）。
 * <p>界面开着时客户端每 {@code 4} tick 请求一次快照；服务端按与 tick 相同的判定填值后回发。
 */
public final class StressConverterNetwork {

    private static final double REACH_SQR = 8.0 * 8.0;

    private StressConverterNetwork() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener(RegisterPayloadHandlersEvent.class, event -> {
            PayloadRegistrar registrar = event.registrar("1").optional();
            registrar.playToClient(ConverterOpenPayload.TYPE, ConverterOpenPayload.CODEC,
                    (payload, context) -> context.enqueueWork(
                            () -> StressConverterScreen.open(payload.pos())));
            registrar.playToClient(ConverterStatePayload.TYPE, ConverterStatePayload.CODEC,
                    (payload, context) -> context.enqueueWork(
                            () -> StressConverterScreen.receive(payload)));
            registrar.playToServer(ConverterStateRequestPayload.TYPE, ConverterStateRequestPayload.CODEC,
                    StressConverterNetwork::handleStateRequest);
        });
    }

    private static void handleStateRequest(ConverterStateRequestPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            BlockPos pos = payload.pos();
            ServerLevel level = player.serverLevel();
            if (player.distanceToSqr(Vec3.atCenterOf(pos)) > REACH_SQR) {
                return;
            }
            if (level.getBlockEntity(pos) instanceof StressConverterBlockEntity converter) {
                ConverterStatePayload state = converter.createState();
                if (state != null) {
                    PacketDistributor.sendToPlayer(player, state);
                }
            }
        });
    }
}
