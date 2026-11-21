package example.contentpack.tech.client;

import com.catoxide.catoxidesbattlerebuild.core.ui.ScreenPanels;
import example.contentpack.tech.TechMenus;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/**
 * 研究界面屏的客户端登记（只在 {@code Dist.CLIENT} 下加载）。
 *
 * <p>容器屏的开屏链是「服务端开菜单 → 客户端按 MenuType 找屏」，屏注册必须走
 * {@link RegisterMenuScreensEvent}：没有这一步，菜单会开但界面不出现。
 *
 * <p>另两条 opt-in 登记都在这里：{@link ScreenPanels} 让 hud-layout 的 F8 认这张屏，
 * {@link TechUiTargets} 让画布 / 研究条 / 右列成为可拖元素。没装布局包时两处都只是
 * 纯静态表，不改变任何行为（R3）。
 */
public final class TechClientScreens {

    private static final ResourceLocation PANEL_ID =
            ResourceLocation.fromNamespaceAndPath("tech_tree_pack", "tech_tree");

    private TechClientScreens() {
    }

    public static void register(IEventBus modBus) {
        ScreenPanels.register(TechTreeScreen.class, PANEL_ID);
        TechUiTargets.register();
        modBus.addListener(RegisterMenuScreensEvent.class, event ->
                event.register(TechMenus.type(), TechTreeScreen::new));
    }
}
