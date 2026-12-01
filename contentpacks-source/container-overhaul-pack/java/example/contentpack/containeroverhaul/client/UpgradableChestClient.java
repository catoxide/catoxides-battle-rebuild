package example.contentpack.containeroverhaul.client;

import com.catoxide.catoxidesbattlerebuild.core.ui.ScreenPanels;
import example.contentpack.containeroverhaul.chest.UpgradableChests;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/** 可升级箱子的客户端接线：菜单屏 + 升级材料 BER。只在客户端初始化里调用。 */
public final class UpgradableChestClient {

    private UpgradableChestClient() {
    }

    public static void register(IEventBus modBus) {
        // 让 F8 容器编辑能整体挪这一屏（leftPos/topPos 一变，格子和底板一起走）
        ScreenPanels.register(UpgradableChestScreen.class,
                ResourceLocation.fromNamespaceAndPath("sagittarius", "chest"));
        modBus.addListener((RegisterMenuScreensEvent event) ->
                event.register(UpgradableChests.CHEST_MENU.get(), UpgradableChestScreen::new));
        modBus.addListener((EntityRenderersEvent.RegisterRenderers event) ->
                event.registerBlockEntityRenderer(UpgradableChests.CHEST_ENTITY.get(),
                        UpgradableChestRenderer::new));
    }
}
