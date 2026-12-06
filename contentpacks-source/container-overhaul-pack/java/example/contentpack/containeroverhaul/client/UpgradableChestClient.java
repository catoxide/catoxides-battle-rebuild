package example.contentpack.containeroverhaul.client;

import com.catoxide.catoxidesbattlerebuild.core.registry.ContentHolders;
import com.catoxide.catoxidesbattlerebuild.core.ui.ScreenPanels;
import example.contentpack.containeroverhaul.chest.UpgradableChestBlockEntity;
import example.contentpack.containeroverhaul.chest.UpgradableChests;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/**
 * 可升级箱子的客户端接线：菜单层 + 升级材料 BER。
 *
 * <p>方块实体类型现在由基座的 {@code BatchContentRegistrar} 注册（数据驱动），
 * 这里按 {@code sagittarius:chest_be} 从 {@link ContentHolders} 取，而不是包自己持有 holder。
 */
public final class UpgradableChestClient {

    private UpgradableChestClient() {
    }

    @SuppressWarnings("unchecked")
    public static void register(IEventBus modBus) {
        // 让 F8 容器编辑能整体挪这一屏（leftPos/topPos 一变，格子和底板一起走）
        ScreenPanels.register(UpgradableChestScreen.class,
                ResourceLocation.fromNamespaceAndPath("sagittarius", "chest"));
        modBus.addListener((RegisterMenuScreensEvent event) ->
                event.register(UpgradableChests.CHEST_MENU.get(), UpgradableChestScreen::new));
        modBus.addListener((EntityRenderersEvent.RegisterRenderers event) -> {
            ContentHolders.blockEntityType(UpgradableChests.CHEST_BE_ID).ifPresent(holder ->
                    event.registerBlockEntityRenderer(
                            (BlockEntityType<UpgradableChestBlockEntity>) holder.get(),
                            UpgradableChestRenderer::new));
        });
    }
}
