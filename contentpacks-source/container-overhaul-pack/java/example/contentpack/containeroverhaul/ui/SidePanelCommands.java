package example.contentpack.containeroverhaul.ui;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * 调试入口：{@code /containeroverhaul sidepanel recover}。
 *
 * <p>把旧侧面板存档（{@link PanelStorage} 0–44）里还没迁走的东西塞进当前解锁的空位。
 * 解锁数现在由装备中的 Curios 扩容件决定（{@code InventoryUpgrades}），所以「扩容到几格」
 * 只能靠换饰品，不再有「直接填升级槽」的命令。
 */
public final class SidePanelCommands {

    private SidePanelCommands() {}

    public static void install() {
        NeoForge.EVENT_BUS.addListener(SidePanelCommands::onRegisterCommands);
    }

    private static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("containeroverhaul")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("sidepanel")
                        .then(Commands.literal("recover").executes(SidePanelCommands::recover))));
    }

    private static int recover(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        int moved = InventoryMigration.recover(player);
        context.getSource().sendSuccess(() -> Component.literal(
                "recovered " + moved + " stack(s) from the old side panel storage"), true);
        return moved;
    }
}
