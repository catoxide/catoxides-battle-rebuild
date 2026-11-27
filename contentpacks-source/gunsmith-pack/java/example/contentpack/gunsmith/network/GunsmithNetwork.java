package example.contentpack.gunsmith.network;

import com.tacz.guns.api.item.attachment.AttachmentType;
import example.contentpack.gunsmith.GunsmithSource;
import example.contentpack.gunsmith.menu.GunsmithMenu;
import example.contentpack.gunsmith.server.GunsmithService;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 枪械图纸 UI 的网络包（双端）。
 * <p>payload id 用主 mod 命名空间；{@code optional()} 让未装本包的客户端不被拒绝。
 */
public final class GunsmithNetwork {

    private GunsmithNetwork() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener(RegisterPayloadHandlersEvent.class, event -> {
            PayloadRegistrar registrar = event.registrar("1").optional();
            registrar.playToServer(GunsmithOpenPayload.TYPE, GunsmithOpenPayload.CODEC,
                    GunsmithNetwork::handleOpen);
            registrar.playToServer(GunsmithAssemblePayload.TYPE, GunsmithAssemblePayload.CODEC,
                    GunsmithNetwork::handleAssemble);
            registrar.playToServer(GunsmithSwapPartPayload.TYPE, GunsmithSwapPartPayload.CODEC,
                    GunsmithNetwork::handleSwapPart);
            registrar.playToServer(GunsmithAttachmentPayload.TYPE, GunsmithAttachmentPayload.CODEC,
                    GunsmithNetwork::handleAttachment);
            registrar.playToServer(GunsmithDisassemblePayload.TYPE, GunsmithDisassemblePayload.CODEC,
                    GunsmithNetwork::handleDisassemble);
        });
    }

    private static void handleOpen(GunsmithOpenPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                GunsmithService.open(player, GunsmithSource.byId(payload.source()));
            }
        });
    }

    private static void handleAssemble(GunsmithAssemblePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player
                    && player.containerMenu instanceof GunsmithMenu menu) {
                int slot = menu.assemble(player, payload.gunId());
                if (slot != GunsmithMenu.NO_GUN) {
                    // 无缝切到成品的改装页：目标固定在刚放下的那把枪上
                    GunsmithService.open(player, GunsmithSource.KEY, slot);
                }
            }
        });
    }

    private static void handleDisassemble(GunsmithDisassemblePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player
                    && player.containerMenu instanceof GunsmithMenu menu
                    && menu.disassemble(player)) {
                GunsmithService.open(player, GunsmithSource.KEY, menu.gunSlot());
            }
        });
    }

    private static void handleSwapPart(GunsmithSwapPartPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player
                    && player.containerMenu instanceof GunsmithMenu menu) {
                menu.swapPart(player, payload.kind(), payload.gunId());
            }
        });
    }

    private static void handleAttachment(GunsmithAttachmentPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)
                    || !(player.containerMenu instanceof GunsmithMenu menu)) {
                return;
            }
            AttachmentType type;
            try {
                type = AttachmentType.valueOf(payload.attachmentType());
            } catch (IllegalArgumentException e) {
                return;
            }
            if (payload.action() == GunsmithAttachmentPayload.INSTALL) {
                menu.installAttachment(player, type);
            } else if (payload.action() == GunsmithAttachmentPayload.UNLOAD) {
                menu.unloadAttachment(player, type);
            }
        });
    }
}
