package example.contentpack.tech.network;

import example.contentpack.tech.TechService;
import example.contentpack.tech.TechTreeMenu;
import example.contentpack.tech.client.TechClientState;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 科技树网络包（双端）。
 * <p>payload id 用主 mod 命名空间；{@code optional()} 让未装本包的客户端不被服务端数据包拒绝。
 */
public final class TechNetwork {

    private TechNetwork() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener(RegisterPayloadHandlersEvent.class, event -> {
            PayloadRegistrar registrar = event.registrar("1").optional();
            registrar.playToClient(TechSyncPayload.TYPE, TechSyncPayload.CODEC,
                    (payload, context) -> context.enqueueWork(() -> TechClientState.receive(
                            payload.unlocked(), payload.points(), payload.visible(),
                            payload.met(), payload.research(),
                            payload.activeNode(), payload.progress())));
            registrar.playToServer(TechStateRequestPayload.TYPE, TechStateRequestPayload.CODEC,
                    TechNetwork::handleStateRequest);
            registrar.playToServer(TechUnlockPayload.TYPE, TechUnlockPayload.CODEC,
                    TechNetwork::handleUnlock);
            registrar.playToServer(TechSubmitPayload.TYPE, TechSubmitPayload.CODEC,
                    TechNetwork::handleSubmit);
            registrar.playToServer(TechPrintPayload.TYPE, TechPrintPayload.CODEC,
                    TechNetwork::handlePrint);
            registrar.playToServer(TechResearchTargetPayload.TYPE, TechResearchTargetPayload.CODEC,
                    TechNetwork::handleResearchTarget);
        });
    }

    private static void handleStateRequest(TechStateRequestPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                TechService.sync(player);
            }
        });
    }

    private static void handleUnlock(TechUnlockPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            TechService.UnlockResult result = TechService.unlock(player, payload.nodeId(), payload.pos());
            switch (result) {
                case OK -> message(player, "tech_tree_pack.msg.unlocked");
                case INSUFFICIENT_RESOURCES -> message(player, "tech_tree_pack.msg.insufficient");
                case MISSING_REQUIREMENT -> message(player, "tech_tree_pack.msg.missing_requirement");
                case NOT_AT_TABLE -> message(player, "tech_tree_pack.msg.not_table");
                case TOO_FAR -> message(player, "tech_tree_pack.msg.too_far");
                case ALREADY_UNLOCKED -> message(player, "tech_tree_pack.msg.already");
                case UNKNOWN_NODE -> message(player, "tech_tree_pack.msg.unknown");
                case NO_TREE -> message(player, "tech_tree_pack.msg.no_tree");
            }
        });
    }

    private static void handleSubmit(TechSubmitPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            // 开屏走菜单后，交付槽就在当前打开的菜单里；坐标以菜单为准，防止拿别处的槽付这张台子的账。
            Container delivery = null;
            if (player.containerMenu instanceof TechTreeMenu menu) {
                if (!menu.tablePos().equals(payload.pos())) {
                    message(player, "tech_tree_pack.msg.not_table");
                    return;
                }
                delivery = menu.deliveryContainer();
            }
            TechService.SubmitResult result =
                    TechService.submitResearch(player, payload.researchId(), payload.pos(), delivery);
            switch (result) {
                case OK -> message(player, "tech_tree_pack.msg.submitted");
                case UNKNOWN -> message(player, "tech_tree_pack.msg.unknown_research");
                case MISSING_REQUIREMENT -> message(player, "tech_tree_pack.msg.missing_requirement");
                case COOLDOWN -> message(player, "tech_tree_pack.msg.cooldown");
                case INSUFFICIENT_RESOURCES -> message(player, "tech_tree_pack.msg.insufficient");
                case NOT_AT_TABLE -> message(player, "tech_tree_pack.msg.not_table");
                case TOO_FAR -> message(player, "tech_tree_pack.msg.too_far");
                case NO_TARGET -> message(player, "tech_tree_pack.msg.no_target");
                case COMPLETE -> message(player, "tech_tree_pack.msg.research_complete");
            }
        });
    }

    private static void handlePrint(TechPrintPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            // 与 handleSubmit 同口径：交付槽在当前打开的菜单里；坐标以菜单为准，防止拿别处的槽付这张台子的账。
            Container delivery = null;
            if (player.containerMenu instanceof TechTreeMenu menu) {
                if (!menu.tablePos().equals(payload.pos())) {
                    message(player, "tech_tree_pack.msg.not_table");
                    return;
                }
                delivery = menu.deliveryContainer();
            }
            TechService.PrintResult result =
                    TechService.printBlueprint(player, payload.nodeId(), payload.pos(), delivery);
            switch (result) {
                case OK -> message(player, "tech_tree_pack.msg.printed");
                case UNKNOWN_NODE -> message(player, "tech_tree_pack.msg.unknown");
                case NOT_AT_TABLE -> message(player, "tech_tree_pack.msg.not_table");
                case TOO_FAR -> message(player, "tech_tree_pack.msg.too_far");
                case NODE_NOT_UNLOCKED -> message(player, "tech_tree_pack.msg.print_not_unlocked");
                case NO_BLUEPRINT -> message(player, "tech_tree_pack.msg.no_blueprint");
                case NO_PAPER -> message(player, "tech_tree_pack.msg.no_paper");
            }
        });
    }

    private static void handleResearchTarget(TechResearchTargetPayload payload,
                                             IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            TechService.TargetResult result =
                    TechService.selectResearch(player, payload.pos(), payload.nodeId());
            switch (result) {
                case OK -> message(player, "tech_tree_pack.msg.research_started");
                case CLEARED -> message(player, "tech_tree_pack.msg.research_stopped");
                case UNKNOWN_NODE -> message(player, "tech_tree_pack.msg.unknown");
                case ALREADY_UNLOCKED -> message(player, "tech_tree_pack.msg.already");
                case MISSING_REQUIREMENT -> message(player, "tech_tree_pack.msg.missing_requirement");
                case NOT_AT_TABLE -> message(player, "tech_tree_pack.msg.not_table");
                case TOO_FAR -> message(player, "tech_tree_pack.msg.too_far");
            }
        });
    }

    private static void message(ServerPlayer player, String key) {
        player.displayClientMessage(Component.translatable(key), true);
    }
}
