package example.contentpack.containeroverhaul.survival;

import example.contentpack.containeroverhaul.curios.CraftingUnlock;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.common.NeoForge;

/**
 * 生存菜单的两条包：
 * <ul>
 *   <li>C2S {@link SurvivalOpenPayload} —— 「我要开物品栏」的意图；服务端判解锁后开
 *       {@link SurvivalMenu}（原版 E 键是纯客户端开屏，自定义菜单只能服务端开）；</li>
 *   <li>S2C {@link SurvivalSupportPayload} —— 登录时宣告服务端装着本包，客户端据此决定
 *       E 键走菜单还是本地屏（见 {@link SurvivalSupport}）。</li>
 * </ul>
 *
 * <p>开屏数据只带解锁状态；菜单内容照原版菜单同步走，不需要额外包。
 */
public final class SurvivalMenuNetwork {

    private SurvivalMenuNetwork() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener(RegisterPayloadHandlersEvent.class, event ->
                event.registrar("1").optional()
                        .playToServer(SurvivalOpenPayload.TYPE, SurvivalOpenPayload.STREAM_CODEC,
                                SurvivalMenuNetwork::handleOpen)
                        .playToClient(SurvivalSupportPayload.TYPE, SurvivalSupportPayload.STREAM_CODEC,
                                SurvivalMenuNetwork::handleSupport));
        NeoForge.EVENT_BUS.addListener(SurvivalMenuNetwork::onLogin);
    }

    public static void sendOpen() {
        PacketDistributor.sendToServer(SurvivalOpenPayload.INSTANCE);
    }

    private static void handleOpen(SurvivalOpenPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            // 只接「当前没有任何容器」的那一次：连按 E 时第二次已被前一次顶掉，直接丢掉。
            // 创造模式仍走原版创造物品栏（本包的 E 键闸门在客户端也跳过创造）。
            if (player.isSpectator() || player.isCreative()
                    || player.containerMenu != player.inventoryMenu) {
                return;
            }
            boolean unlocked = CraftingUnlock.unlocked(player);
            player.openMenu(new SimpleMenuProvider(
                            (id, inventory, p) -> new SurvivalMenu(id, inventory, unlocked),
                            Component.translatable("container.crafting")),
                    buffer -> buffer.writeBoolean(unlocked));
        });
    }

    private static void handleSupport(SurvivalSupportPayload payload, IPayloadContext context) {
        context.enqueueWork(SurvivalSupport::mark);
    }

    /** 登录时宣告一次；客户端收到后 E 键才走服务端菜单。 */
    private static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, SurvivalSupportPayload.INSTANCE);
        }
    }
}