package example.contentpack.containeroverhaul.client;

import example.contentpack.containeroverhaul.survival.SurvivalMenuNetwork;
import example.contentpack.containeroverhaul.survival.SurvivalSupport;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * E 键换屏：原版 {@code InventoryScreen} → 我们的屏。
 *
 * <p>原版 E 键直接 {@code setScreen(new InventoryScreen(player))}，{@code Minecraft#setScreen}
 * 会发 {@code ScreenEvent.Opening}，所以这里就是拦截点（core 不需要新挂载点）。
 *
 * <p>两条路：
 * <ul>
 *   <li><b>服务端装着本包</b>（登录时宣告过，{@link SurvivalSupport}）：取消本地开屏，
 *       改发开屏意图 —— 3×3 要真菜单，菜单只能在服务端开（{@link SurvivalMenuScreen}）；</li>
 *   <li><b>服务端没有</b>：退回本地回退屏（{@link SurvivalInventoryScreen}，仍是
 *       {@code player.inventoryMenu}）—— 不发服务端不认识的包，界面照旧可用。</li>
 * </ul>
 *
 * <p>只接管「恰好是原版物品栏屏」的那一个实例类：创造模式屏不是 {@code InventoryScreen}，
 * 天然不命中；其它 mod 自己的物品栏子类也不动。
 */
public final class SurvivalScreenSwap {

    private SurvivalScreenSwap() {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener(SurvivalScreenSwap::onOpening);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingIn event) -> SurvivalSupport.reset());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> SurvivalSupport.reset());
    }

    private static void onOpening(ScreenEvent.Opening event) {
        Screen screen = event.getNewScreen();
        if (screen == null || screen.getClass() != InventoryScreen.class) {
            return;
        }
        Player player = Minecraft.getInstance().player;
        if (player == null || player.isCreative() || player.isSpectator()) {
            return;
        }
        if (SurvivalSupport.available()) {
            // 先等一帧服务端的开屏包；本地屏不先开，免得 2×2 闪一下再变 3×3。
            event.setCanceled(true);
            SurvivalMenuNetwork.sendOpen();
            return;
        }
        event.setNewScreen(new SurvivalInventoryScreen(player));
    }
}