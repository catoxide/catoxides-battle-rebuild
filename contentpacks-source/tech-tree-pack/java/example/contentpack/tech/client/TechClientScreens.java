package example.contentpack.tech.client;

import example.contentpack.tech.TechMenus;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/**
 * 研究界面屏的客户端登记（只在 {@code Dist.CLIENT} 下加载）。
 *
 * <p>容器屏的开屏链是「服务端开菜单 → 客户端按 MenuType 找屏」，屏注册必须走
 * {@link RegisterMenuScreensEvent}：没有这一步，菜单会开但界面不出现。
 */
public final class TechClientScreens {

    private TechClientScreens() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener(RegisterMenuScreensEvent.class, event ->
                event.register(TechMenus.type(), TechTreeScreen::new));
    }
}
