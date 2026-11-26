package example.contentpack.containeroverhaul.client;

import example.contentpack.containeroverhaul.survival.SurvivalMenus;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/**
 * 生存菜单屏的客户端登记：服务端开菜单后，客户端按 MenuType 找屏，没有这一步菜单会开但界面不出现。
 *
 * <p>同一处把「服务端支持」的宣告接上：登录 / 换连接时清掉，收到宣告后置位
 * （{@code SurvivalMenuNetwork} 的客户端分支调用 {@code SurvivalSupport#mark}）。
 */
public final class SurvivalMenuScreens {

    private SurvivalMenuScreens() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener(RegisterMenuScreensEvent.class, event ->
                event.register(SurvivalMenus.type(), SurvivalMenuScreen::new));
    }
}